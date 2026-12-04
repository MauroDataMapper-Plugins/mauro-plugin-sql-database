package org.maurodata.plugin.sql.database.duckdb

import com.zaxxer.hikari.HikariConfig
import com.zaxxer.hikari.HikariDataSource
import groovy.json.JsonSlurper
import groovy.transform.CompileStatic
import groovy.util.logging.Slf4j
import org.maurodata.plugin.sql.database.SQLDatabaseDomain
import org.maurodata.plugin.sql.database.SQLReadQueryValidator

import java.nio.file.Files
import java.nio.file.Path
import java.sql.Connection
import java.sql.DriverManager
import java.sql.PreparedStatement
import java.sql.ResultSet
import java.sql.SQLException
import java.util.Properties
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Proxy
import java.util.concurrent.TimeUnit
import java.util.stream.Stream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream

/** Loads tabular files into a temporary DuckDB database for the shared SQL catalogue harness. */
@Slf4j
@CompileStatic
class DuckDBFileSQLDatabaseDomain extends SQLDatabaseDomain {
    static final String NAMESPACE = 'org.maurodata.plugins.duckdb'

    @Override
    String getNAMESPACE() { NAMESPACE }

    @Override
    String enumerationTypeLabel(String schemaName, String tableLabel, String columnLabel) { tableLabel + '.' + columnLabel }

    @Override
    String binStart(Number lowestBinValue, Number binInterval, String columnName) {
        'CAST(' + lowestBinValue + ' + floor((' + escapeIdentifier(columnName) + ' - ' + lowestBinValue +
            ') / ' + binInterval + ') * ' + binInterval + ' AS BIGINT)'
    }

    @Override
    Map<String, String> enumerationValuesToMapString(String enumerationValues) {
        Map<String, Object> parsed = parseJsonObject(enumerationValues)
        Map<String, String> result = new LinkedHashMap<>()
        parsed.each { String key, Object value -> result[key] = value == null ? '<null>' : value.toString() }
        result
    }

    @Override
    Map<String, Long> enumerationSummaryMetadataValuesToMapLong(String enumerationSummaryMetadataValues) {
        parseJsonObject(enumerationSummaryMetadataValues).collectEntries { String key, Object value ->
            [(key): value == null ? 0L : Long.valueOf(value.toString())]
        } as Map<String, Long>
    }

    @Override
    Map<String, Long> enumerationSummaryMetadataIntervalsToMapLong(String enumerationSummaryMetadataIntervals) {
        enumerationSummaryMetadataValuesToMapLong(enumerationSummaryMetadataIntervals)
    }

    private static Map<String, Object> parseJsonObject(String json) {
        if (!json?.trim()) return [:]
        Object parsed = new JsonSlurper().parseText(json)
        if (!(parsed instanceof Map)) throw new IllegalArgumentException('DuckDB summary query did not return a JSON object')
        Map<String, Object> result = new LinkedHashMap<>()
        ((Map) parsed).each { Object key, Object value -> result[key.toString()] = value }
        result
    }

    @Override
    javax.sql.DataSource getDatasource(Map<String, Object> params, String catalogName) {
        if (!params.sourcePath) throw new IllegalArgumentException('DuckDB file source requires a path setting')
        Path source = Path.of(params.sourcePath.toString()).toAbsolutePath().normalize()
        if (!Files.exists(source) || !Files.isReadable(source)) throw new IllegalArgumentException("DuckDB file source is not readable: " + source)
        Path work = null
        try {
            source = source.toRealPath()
            Path tempRoot = params.tempDirectory == null || !params.tempDirectory.toString().trim() ?
                Path.of(System.getProperty('java.io.tmpdir')) : Path.of(params.tempDirectory.toString()).toAbsolutePath().normalize()
            Files.createDirectories(tempRoot)
            if (!Files.isDirectory(tempRoot) || !Files.isWritable(tempRoot)) {
                throw new IllegalArgumentException("Temporary directory is not writable: ${tempRoot}")
            }
            work = Files.createTempDirectory(tempRoot, 'mauro-file-catalogue-')
            Path database = work.resolve('source.duckdb')
            Path duckDbTemp = Files.createDirectory(work.resolve('duckdb-temp'))
            Properties duckDbProperties = new Properties()
            duckDbProperties.setProperty('temp_directory', duckDbTemp.toString())
            Class.forName('org.duckdb.DuckDBDriver')
            if (Files.isRegularFile(source) && source.fileName.toString().toLowerCase(Locale.ROOT).endsWith('.zip')) {
                source = extractFileArchive(source, work.resolve('archive'))
            }
            if (Files.isRegularFile(source) && !isSupportedFile(source)) {
                throw new IllegalArgumentException('DuckDB file source must use .csv, .tsv, .psv, .tab, .parquet, or .zip')
            }
            boolean firstRowIsHeader = params.delimitedFirstRowIsHeader == null || params.delimitedFirstRowIsHeader as boolean
            String headers = params.delimitedHeaders?.toString()?.trim()
            if (!firstRowIsHeader && !headers) {
                throw new IllegalArgumentException('Delimited file sources without a header row require the headers setting')
            }
            try (Connection connection = DriverManager.getConnection('jdbc:duckdb:' + database, duckDbProperties)) {
                loadTables(connection, source, firstRowIsHeader, params.delimitedDetectTypes == null || params.delimitedDetectTypes as boolean, headers)
            }
            HikariConfig config = new HikariConfig()
            config.setJdbcUrl('jdbc:duckdb:' + database)
            config.setDriverClassName('org.duckdb.DuckDBDriver')
            config.setDataSourceProperties(duckDbProperties)
            // DuckDB does not implement Connection.setReadOnly; the importer marks connections
            // read-only through the shared JDBC contract, so the adapter supplies a no-op shim.
            config.setReadOnly(false)
            config.setMaximumPoolSize(16)
            config.setConnectionTimeout(TimeUnit.MINUTES.toMillis(1))
            new TemporaryDuckDBDataSource(config, work)
        } catch (Exception exception) {
            if (work != null) removeTree(work)
            if (exception instanceof RuntimeException) throw (RuntimeException) exception
            throw new IllegalArgumentException('Unable to load file source: ' + exception.message, exception)
        }
    }

    private static Path extractFileArchive(Path archive, Path destination) {
        Files.createDirectories(destination)
        Path normalizedRoot = destination.toAbsolutePath().normalize()
        ZipInputStream zip = new ZipInputStream(Files.newInputStream(archive))
        try {
            ZipEntry entry
            byte[] buffer = new byte[8192]
            while ((entry = zip.nextEntry) != null) {
                Path output = normalizedRoot.resolve(entry.name).normalize()
                if (!output.startsWith(normalizedRoot)) throw new IllegalArgumentException("File archive entry escapes its destination: '${entry.name}'")
                if (entry.isDirectory()) {
                    Files.createDirectories(output)
                } else if (isSupportedFile(output)) {
                    Files.createDirectories(output.parent)
                    Files.newOutputStream(output).withCloseable { stream ->
                        int read
                        while ((read = zip.read(buffer)) != -1) stream.write(buffer, 0, read)
                    }
                }
                zip.closeEntry()
            }
        } finally {
            zip.close()
        }
        normalizedRoot
    }

    private static void loadTables(Connection connection, Path source, boolean firstRowIsHeader,
                                   boolean detectTypes, String headers) {
        Map<String, Path> tableFiles = new LinkedHashMap<>()
        if (Files.isRegularFile(source)) {
            tableFiles['main.' + basename(source)] = source
        } else {
            Stream<Path> paths = Files.walk(source)
            try {
                paths.filter { Path path -> Files.isRegularFile(path) && isSupportedFile(path) }.forEach { Path file ->
                    Path parent = file.parent
                    if (parent != source && parent.parent != source) {
                        throw new IllegalArgumentException("File source contains a nested directory deeper than one schema level: '${source.relativize(file)}'")
                    }
                    String schema = parent == source ? 'main' : parent.fileName.toString()
                    String relation = schema + '.' + basename(file)
                    if (tableFiles.containsKey(relation)) throw new IllegalArgumentException("Multiple files map to relation '" + relation + "'")
                    tableFiles[relation] = file
                }
            } finally {
                paths.close()
            }
        }
        tableFiles.each { String relation, Path file ->
            List<String> parts = relation.split(/\./, -1) as List<String>
            String schema = parts[0]
            String table = parts[1]
            if (schema != 'main') connection.createStatement().execute('CREATE SCHEMA IF NOT EXISTS ' + escape(schema))
            String input = file.toAbsolutePath().normalize().toString().replace("'", "''")
            String readTable
            if (isParquetFile(file)) {
                readTable = "SELECT * FROM read_parquet('" + input + "')"
            } else {
                String headerOption = 'header = ' + firstRowIsHeader
                String typeOption = detectTypes ? 'auto_detect = true' : 'all_varchar = true'
                String namesOption = headers?.trim() ? ', names = [' + headers.split(',', -1).collect { String item -> "'${item.trim().replace("'", "''")}'" }.join(', ') + ']' : ''
                readTable = "SELECT * FROM read_csv_auto('" + input + "', " + headerOption + ', ' + typeOption + ', normalize_names = false' + namesOption + ')'
            }
            connection.createStatement().execute('CREATE TABLE ' + escape(schema) + '.' + escape(table) + ' AS ' + readTable)
        }
    }

    private static boolean isSupportedFile(Path file) {
        String name = file.fileName.toString().toLowerCase(Locale.ROOT)
        ['.csv', '.tsv', '.psv', '.tab', '.parquet'].any { String suffix -> name.endsWith(suffix) }
    }

    private static boolean isParquetFile(Path file) {
        file.fileName.toString().toLowerCase(Locale.ROOT).endsWith('.parquet')
    }

    private static String basename(Path file) {
        String name = file.fileName.toString()
        int dot = name.lastIndexOf('.')
        dot > 0 ? name.substring(0, dot) : name
    }

    private static String escape(String identifier) { '"' + identifier.replace('"', '""') + '"' }

    private static void removeTree(Path root) {
        if (root == null || !Files.exists(root)) return
        Stream<Path> paths = Files.walk(root)
        try {
            paths.sorted(Comparator.reverseOrder()).forEach { Path path ->
                try { Files.deleteIfExists(path) } catch (Exception ignored) { }
            }
        } finally {
            paths.close()
        }
    }

    private static class TemporaryDuckDBDataSource extends HikariDataSource {
        private final Path workDirectory
        TemporaryDuckDBDataSource(HikariConfig config, Path workDirectory) {
            super(config)
            this.workDirectory = workDirectory
        }
        @Override
        void close() {
            super.close()
            removeTree(workDirectory)
        }
    }

    @Override
    Connection getConnection(javax.sql.DataSource dataSource, Map<String, Object> params) {
        Connection delegate = dataSource.getConnection()
        (Connection) Proxy.newProxyInstance(Connection.class.classLoader, [Connection] as Class[], { Object proxy, java.lang.reflect.Method method, Object[] arguments ->
            if (method.name == 'setReadOnly' && method.parameterCount == 1) return null
            try {
                method.invoke(delegate, arguments)
            } catch (InvocationTargetException exception) {
                throw exception.targetException
            }
        } as java.lang.reflect.InvocationHandler)
    }

    @Override
    String queryForConnectionTest() { 'SELECT 1' }

    @Override
    List<Object> connectionTestAssert() { [1] as List<Object> }

    @Override
    String escapeIdentifier(String name) { escape(name) }

    @Override
    String pathToTable(String catalogName, String schemaName, String tableName) {
        String query = virtualRelations[virtualRelationKey(schemaName, tableName)]
        query ? '(' + query + ') AS ' + escape(tableName) : escape(schemaName) + '.' + escape(tableName)
    }

    @Override
    String lookupCodeDescriptionSql(String display, String value, String table, String identifier) {
        boolean query = table != null && table ==~ /(?is)^\s*(select|with)\b.*/
        String source = query ? '(' + SQLReadQueryValidator.validate(table) + ') AS enum_lookup' : table
        String displayColumn = query ? 'enum_lookup.' + escapeIdentifier(display) : escapeIdentifier(display)
        String valueColumn = query ? 'enum_lookup.' + escapeIdentifier(value) : escapeIdentifier(value)
        '(SELECT first(' + displayColumn + ') FROM ' + source + ' WHERE ' + valueColumn + ' = ' + identifier + ' AND ' + displayColumn + ' IS NOT NULL)'
    }

    @Override
    String countWhere(String columnName, String whereClause) { 'count(CASE WHEN ' + whereClause + ' THEN 1 END)' }

    @Override
    String greatest(String first, String second) { 'greatest(' + first + ', ' + second + ')' }

    @Override
    boolean canReadTable(Connection connection, String catalogName, String schemaName, String tableName) {
        try (PreparedStatement statement = connection.prepareStatement('SELECT 1 FROM ' + pathToTable(catalogName, schemaName, tableName) + ' LIMIT 1')) {
            statement.executeQuery().close()
            true
        } catch (SQLException ignored) { false }
    }

    @Override
    boolean relationExists(Connection connection, String catalogName, String schemaName, String tableName) {
        try (PreparedStatement statement = connection.prepareStatement('SELECT 1 FROM information_schema.tables WHERE table_schema = ? AND table_name = ? LIMIT 1')) {
            statement.setString(1, schemaName)
            statement.setString(2, tableName)
            ResultSet results = statement.executeQuery()
            try { results.next() } finally { results.close() }
        }
    }

    @Override
    PreparedStatement queryForCatalogs(Connection connection, String catalogName) {
        PreparedStatement statement = connection.prepareStatement('SELECT ? AS catalog_name, CAST(NULL AS VARCHAR) AS comment')
        statement.setString(1, catalogName)
        statement
    }

    @Override
    PreparedStatement queryForSchema(Connection connection, String catalogName, List<String> schemaNames = [], List<String> excludeSchemaNames = []) {
        StringBuilder sql = new StringBuilder("SELECT ? AS catalog_name, schema_name, NULL AS comment FROM information_schema.schemata s WHERE catalog_name = current_database() AND schema_name NOT IN ('information_schema', 'pg_catalog') AND EXISTS (SELECT 1 FROM information_schema.tables t WHERE t.table_catalog = current_database() AND t.table_schema = s.schema_name AND t.table_type = 'BASE TABLE')")
        appendIn(sql, 'schema_name', schemaNames, true)
        appendIn(sql, 'schema_name', excludeSchemaNames, false)
        sql.append(' ORDER BY schema_name')
        PreparedStatement statement = connection.prepareStatement(sql.toString())
        statement.setString(1, catalogName)
        bind(statement, 2, schemaNames, excludeSchemaNames)
        statement
    }

    @Override
    List<PreparedStatement> queryForTables(Connection connection, String catalogName, List<String> schemaNames,
                                           List<String> excludeSchemaNames, List<String> excludeTablesLike,
                                           List<String> includeTablesLike, boolean includeViews) {
        StringBuilder sql = new StringBuilder("SELECT ? AS table_catalog, table_schema, table_name, NULL AS comment FROM information_schema.tables WHERE table_catalog = current_database() AND table_type = 'BASE TABLE'")
        appendIn(sql, 'table_schema', schemaNames, true)
        appendIn(sql, 'table_schema', excludeSchemaNames, false)
        appendLike(sql, 'table_name', excludeTablesLike, false)
        appendLike(sql, 'table_name', includeTablesLike, true)
        sql.append(' ORDER BY table_schema, table_name')
        PreparedStatement statement = connection.prepareStatement(sql.toString())
        statement.setString(1, catalogName)
        bind(statement, 2, schemaNames, excludeSchemaNames, excludeTablesLike, includeTablesLike)
        [statement]
    }

    @Override
    PreparedStatement queryForColumns(Connection connection, String catalogName, List<String> schemaNames,
                                      List<String> excludeSchemaNames, List<String> excludeTablesLike,
                                      List<String> includeTablesLike) {
        StringBuilder sql = new StringBuilder('SELECT ? AS table_catalog, table_schema, table_name, column_name, data_type, ordinal_position, true AS is_nullable, NULL AS comment FROM information_schema.columns WHERE table_catalog = current_database()')
        appendIn(sql, 'table_schema', schemaNames, true)
        appendIn(sql, 'table_schema', excludeSchemaNames, false)
        appendLike(sql, 'table_name', excludeTablesLike, false)
        appendLike(sql, 'table_name', includeTablesLike, true)
        sql.append(' ORDER BY table_schema, table_name, ordinal_position')
        PreparedStatement statement = connection.prepareStatement(sql.toString())
        statement.setString(1, catalogName)
        bind(statement, 2, schemaNames, excludeSchemaNames, excludeTablesLike, includeTablesLike)
        statement
    }

    private static void appendIn(StringBuilder sql, String column, List<String> values, boolean include) {
        if (values) sql.append(' AND ').append(column).append(include ? ' IN (' : ' NOT IN (')
            .append(values.collect { '?' }.join(', ')).append(')')
    }

    private static void appendLike(StringBuilder sql, String column, List<String> values, boolean include) {
        if (!values) return
        sql.append(' AND (').append(values.collect { include ? column + ' LIKE ?' : column + ' NOT LIKE ?' }
            .join(include ? ' OR ' : ' AND ')).append(')')
    }

    private static void bind(PreparedStatement statement, int index, List<String> schemas, List<String> excludedSchemas,
                             List<String> excludedTables = [], List<String> includedTables = []) {
        schemas?.each { String value -> statement.setString(index++, value) }
        excludedSchemas?.each { String value -> statement.setString(index++, value) }
        excludedTables?.each { String value -> statement.setString(index++, '%' + value + '%') }
        includedTables?.each { String value -> statement.setString(index++, '%' + value + '%') }
    }

    @Override
    String queryForEnumerationValues(String catalogName, String schemaName, String tableName, String columnName, String codeValue, String description, long maxValues) {
        valueExpressionAsLabel('(SELECT json_group_object(CAST(cv AS VARCHAR), CAST(d AS VARCHAR)) FROM (SELECT DISTINCT ' +
            codeValue + ' AS cv, ' + description + ' AS d FROM ' + pathToTable(catalogName, schemaName, tableName) +
            ' ORDER BY cv LIMIT ' + maxValues + ') enum_values)', columnName)
    }

    @Override
    String queryForSummaryMetadataForEnumerations(String catalogName, String schemaName, String tableName, String columnName, String codeValue, String count, long maxValues) {
        valueExpressionAsLabel('(SELECT json_group_object(CAST(v AS VARCHAR), CAST(c AS BIGINT)) FROM (SELECT ' +
            codeValue + ' AS v, ' + count + ' AS c FROM ' + pathToTable(catalogName, schemaName, tableName) +
            ' GROUP BY ' + escapeIdentifier(columnName) + ' ORDER BY v LIMIT ' + maxValues + ') enum_counts)', columnName)
    }

    private String dateHistogram(String intervalLabel, String count, List<String> aliases, List<String> expressions,
                                 String catalogName, String schemaName, String tableName, String asLabel) {
        String selected = expressions.collect { String expression -> expression + ' AS ' + escapeIdentifier(aliases[expressions.indexOf(expression)]) }.join(', ')
        String grouped = expressions.join(', ')
        String ordered = aliases.collect { String alias -> escapeIdentifier(alias) }.join(', ')
        String inner = 'SELECT ' + selected + ', count(*) AS "count" FROM ' + pathToTable(catalogName, schemaName, tableName) +
            ' WHERE ' + expressions.first() + ' IS NOT NULL GROUP BY ' + grouped
        valueExpressionAsLabel('(SELECT json_group_object(CAST(label AS VARCHAR), CAST(c AS BIGINT)) FROM (SELECT ' +
            intervalLabel + ' AS label, ' + count + ' AS c FROM (' + inner + ') date_bins ORDER BY ' + ordered + ') date_counts)', asLabel)
    }

    @Override
    String queryForSummaryMetadataForDateCenturies(String label, String count, String century, String catalogName, String schemaName, String tableName, String asLabel) {
        dateHistogram(label, count, ['century'], [century], catalogName, schemaName, tableName, asLabel)
    }
    @Override
    String queryForSummaryMetadataForDateDecades(String label, String count, String decade, String catalogName, String schemaName, String tableName, String asLabel) {
        dateHistogram(label, count, ['decade'], [decade], catalogName, schemaName, tableName, asLabel)
    }
    @Override
    String queryForSummaryMetadataForDateYears(String label, String count, String year, String catalogName, String schemaName, String tableName, String asLabel) {
        dateHistogram(label, count, ['year'], [year], catalogName, schemaName, tableName, asLabel)
    }
    @Override
    String queryForSummaryMetadataForDateMonthsYears(String label, String count, String year, String month, String catalogName, String schemaName, String tableName, String asLabel) {
        dateHistogram(label, count, ['year', 'month'], [year, month], catalogName, schemaName, tableName, asLabel)
    }
    @Override
    String queryForSummaryMetadataForDateDaysMonthsYears(String label, String count, String year, String month, String day, String catalogName, String schemaName, String tableName, String asLabel) {
        dateHistogram(label, count, ['year', 'month', 'day'], [year, month, day], catalogName, schemaName, tableName, asLabel)
    }
    @Override
    String queryForSummaryMetadataForInteger(String label, String count, String binStart, String catalogName, String schemaName, String tableName, String asLabel) {
        String sql = '(SELECT json_group_object(CAST(label AS VARCHAR), CAST(c AS BIGINT)) FROM (SELECT ' +
            label + ' AS label, ' + count + ' AS c, "binStart" FROM (SELECT ' + binStart +
            ' AS "binStart", count(*) AS "count" FROM ' + pathToTable(catalogName, schemaName, tableName) +
            ' GROUP BY ' + binStart + ') integer_bins ORDER BY "binStart") integer_counts)'
        valueExpressionAsLabel(sql, asLabel)
    }

    @Override
    String twoDigits(String valueExpression) { "lpad(cast(${valueExpression} AS VARCHAR), 2, '0')" }

    @Override
    String normaliseEnumerationValueSql(String expression) {
        'CASE WHEN ' + expression + " IS NULL THEN '<null>' WHEN trim(cast(" + expression +
            " AS VARCHAR)) = '' THEN '<blank>' ELSE replace(trim(cast(" + expression + " AS VARCHAR)), chr(0), '�') END"
    }

    @Override
    String normaliseEnumerationLookupValueSql(String expression) {
        'replace(' + normaliseEnumerationValueSql(expression) + ", '\\\\', '\\\\\\\\')"
    }

    @Override
    boolean isDate(String type) { type?.equalsIgnoreCase('DATE') }
    @Override
    boolean isDateTime(String type) { type?.toUpperCase(Locale.ROOT)?.startsWith('TIMESTAMP') }
    @Override
    boolean isTime(String type) { type?.toUpperCase(Locale.ROOT)?.startsWith('TIME') }
    @Override
    boolean isString(String type) { type != null && type.toUpperCase(Locale.ROOT) in ['CHAR', 'VARCHAR', 'STRING', 'TEXT'] }
    @Override
    boolean isInteger(String type) { type != null && type.toUpperCase(Locale.ROOT) in ['TINYINT', 'SMALLINT', 'INTEGER', 'INT', 'BIGINT', 'HUGEINT'] }
    @Override
    boolean isDecimal(String type) { type != null && type.toUpperCase(Locale.ROOT) in ['DECIMAL', 'NUMERIC', 'FLOAT', 'REAL', 'DOUBLE'] }
    @Override
    boolean isLOB(String type) { type != null && type.toUpperCase(Locale.ROOT) in ['BLOB', 'BYTEA'] }
    @Override
    String centuryFromDate(String columnName) { 'CAST(floor(year(' + escapeIdentifier(columnName) + ') / 100) * 100 AS BIGINT)' }
    @Override
    String decadeFromDate(String columnName) { 'CAST(floor(year(' + escapeIdentifier(columnName) + ') / 10) * 10 AS BIGINT)' }
    @Override
    String yearFromDate(String columnName) { 'year(' + escapeIdentifier(columnName) + ')' }
    @Override
    String monthFromDate(String columnName) { 'month(' + escapeIdentifier(columnName) + ')' }
    @Override
    String dayFromDate(String columnName) { 'day(' + escapeIdentifier(columnName) + ')' }
}
