package org.maurodata.plugin.sql.database.source

import groovy.transform.CompileStatic
import org.maurodata.plugin.sql.database.SQLDatabaseDomain
import org.maurodata.plugin.sql.database.SQLQueryLineageAnalyzer
import org.maurodata.plugin.sql.database.SQLQueryLineageModel
import org.maurodata.plugin.sql.database.SQLQueryLineageModelBuilder
import org.maurodata.plugin.sql.database.SQLReadQueryValidator
import net.sf.jsqlparser.statement.select.Select

import java.nio.file.Files
import java.nio.file.Path
import java.sql.Connection
import java.sql.PreparedStatement
import java.sql.ResultSet
import java.sql.ResultSetMetaData
import java.sql.SQLException

/** Validated SQL files exposed as virtual relations for one catalogue run. */
@CompileStatic
final class QueryDirectorySource {
    final Path directory
    final Map<String, String> queries
    /** Static query lineage, enriched with JDBC wildcard metadata after column discovery. */
    final Map<String, Map<String, Object>> lineageAnalyses
    /** Canonical format-neutral Component/Item/ItemLink graph for each query. */
    final Map<String, SQLQueryLineageModel> lineageModels
    private final Map<String, String> sourceCode

    private QueryDirectorySource(Path directory, Map<String, String> queries,
                                 Map<String, Map<String, Object>> lineageAnalyses,
                                 Map<String, SQLQueryLineageModel> lineageModels, Map<String, String> sourceCode) {
        this.directory = directory
        this.queries = Collections.unmodifiableMap(new LinkedHashMap<>(queries))
        this.lineageAnalyses = Collections.unmodifiableMap(new LinkedHashMap<>(lineageAnalyses))
        // Column discovery can enrich wildcard analysis from JDBC metadata, so this map stays
        // internally mutable and is replaced by fresh model snapshots after that enrichment.
        this.lineageModels = new LinkedHashMap<>(lineageModels)
        this.sourceCode = Collections.unmodifiableMap(new LinkedHashMap<>(sourceCode))
    }

    static QueryDirectorySource load(Object configuredPath, SQLDatabaseDomain dialect) {
        if (!configuredPath?.toString()?.trim()) throw new IllegalArgumentException('Query source requires a path setting')
        Path root = Path.of(configuredPath.toString()).toAbsolutePath().normalize()
        if (!Files.isDirectory(root) || !Files.isReadable(root)) throw new IllegalArgumentException("Query source directory is not readable: ${root}")

        Map<String, String> queries = new LinkedHashMap<>()
        Map<String, Map<String, Object>> lineageAnalyses = new LinkedHashMap<>()
        Map<String, SQLQueryLineageModel> lineageModels = new LinkedHashMap<>()
        Map<String, String> sourceCode = new LinkedHashMap<>()
        try (java.util.stream.Stream<Path> paths = Files.walk(root)) {
            List<Path> files = paths.filter { Path path -> Files.isRegularFile(path) }.sorted().toList()
            for (Path file : files) {
                String relative = root.relativize(file).toString().replace('\\', '/')
                if (!relative.toLowerCase(Locale.ROOT).endsWith('.sql')) continue
                Path relativePath = root.relativize(file)
                if (relativePath.nameCount > 2) throw new IllegalArgumentException("Query files may be at the root or one schema directory below it: ${relative}")
                String schema = relativePath.nameCount == 1 ? 'main' : relativePath.getName(0).toString()
                String filename = relativePath.getFileName().toString()
                String table = filename.substring(0, filename.length() - 4)
                if (!schema.trim() || !table.trim()) throw new IllegalArgumentException("Invalid query file path: ${relative}")
                String sql = Files.readString(file)
                Select parsed
                try {
                    parsed = SQLReadQueryValidator.validateSelect(sql, dialect.lookupQueryUsesSquareBracketIdentifiers())
                } catch (IllegalArgumentException exception) {
                    throw new IllegalArgumentException("Invalid query file '${relative}': ${exception.message}", exception)
                }
                if (SQLReadQueryValidator.containsBindParameter(parsed)) {
                    throw new IllegalArgumentException("Query file '${relative}' contains a parameter; query source files must not use parameters")
                }
                // Re-render the parsed statement so trailing comments or separators cannot escape the derived table.
                String checked = parsed.toString()
                String key = SQLDatabaseDomain.virtualRelationKey(schema, table)
                if (queries.containsKey(key)) throw new IllegalArgumentException("Duplicate query relation '${key}'")
                queries[key] = checked
                Map<String, Object> analysis = SQLQueryLineageAnalyzer.analyze(checked, schema + '.' + table,
                    dialect.lookupQueryUsesSquareBracketIdentifiers())
                lineageAnalyses[key] = analysis
                lineageModels[key] = SQLQueryLineageModelBuilder.build(analysis)
                sourceCode[key] = sql.trim()
            }
        } catch (IOException exception) {
            throw new IllegalArgumentException("Unable to read query source directory '${root}': ${exception.message}", exception)
        }
        if (queries.isEmpty()) throw new IllegalArgumentException("Query source directory contains no .sql files: ${root}")
        new QueryDirectorySource(root, queries, lineageAnalyses, lineageModels, sourceCode)
    }

    List<Map<String, Object>> schemaRows(String catalogName) {
        Set<String> names = new TreeSet<>()
        for (String key : queries.keySet()) names.add(key.substring(0, key.indexOf('\u0000')))
        List<Map<String, Object>> rows = []
        for (String schema : names) rows.add([schema_name: schema, comment: null, table_catalog: catalogName,
                                              catalog_name: catalogName] as Map<String, Object>)
        rows
    }

    List<Map<String, Object>> tableRows(String catalogName, List<String> includeLike, List<String> excludeLike,
                                        boolean includeQuerySourceCode = false) {
        List<Map<String, Object>> rows = []
        for (String key : new TreeSet<String>(queries.keySet())) {
            String schema = key.substring(0, key.indexOf('\u0000'))
            String table = key.substring(key.indexOf('\u0000') + 1)
            boolean included = includeLike == null || includeLike.isEmpty()
            if (!included) for (String part : includeLike) if (table.toLowerCase(Locale.ROOT).contains(part.toLowerCase(Locale.ROOT))) included = true
            boolean excluded = false
            if (excludeLike != null) for (String part : excludeLike) if (table.toLowerCase(Locale.ROOT).contains(part.toLowerCase(Locale.ROOT))) excluded = true
            if (included && !excluded) {
                Map<String, Object> row = [table_catalog: catalogName, table_schema: schema, table_name: table,
                                           table_type: 'QUERY', comment: null] as Map<String, Object>
                if (includeQuerySourceCode) row.source_code = sourceCode[key]
                rows.add(row)
            }
        }
        rows
    }

    List<Map<String, Object>> columnRows(Connection connection, SQLDatabaseDomain dialect, String catalogName,
                                         List<Map<String, Object>> tableRows) {
        List<Map<String, Object>> rows = []
        for (Map<String, Object> table : tableRows) {
            String schema = table.table_schema.toString()
            String name = table.table_name.toString()
            String sql = queries[SQLDatabaseDomain.virtualRelationKey(schema, name)]
            PreparedStatement statement = null
            ResultSet results = null
            try {
                ResultSetMetaData metadata = null
                if (dialect.supportsPreparedQueryMetadata()) try {
                    statement = connection.prepareStatement(sql)
                    metadata = statement.metaData
                } catch (SQLException ignored) {
                    // Some JDBC drivers cannot prepare a query without executing it; use their
                    // execution path as the dialect fallback below.
                    statement?.close()
                    statement = null
                }
                if (metadata == null) {
                    if (statement == null) statement = connection.prepareStatement(sql)
                    statement.setMaxRows(1)
                    results = statement.executeQuery()
                    metadata = results.metaData
                    // Some drivers initialise result metadata only after the cursor starts.
                    results.next()
                }
                if (metadata == null) throw new IllegalArgumentException("JDBC driver returned no result metadata for query '${schema}.${name}'")
                String relationKey = SQLDatabaseDomain.virtualRelationKey(schema, name)
                Map<String, Object> analysis = lineageAnalyses[relationKey]
                SQLQueryLineageAnalyzer.resolveWildcards(analysis, metadata)
                lineageModels[relationKey] = SQLQueryLineageModelBuilder.build(analysis)
                Set<String> columnLabels = new HashSet<>()
                for (int index = 1; index <= metadata.columnCount; index++) {
                    String label = metadata.getColumnLabel(index)
                    if (!label?.trim()) label = metadata.getColumnName(index)
                    if (!label?.trim()) throw new IllegalArgumentException("Query '${schema}.${name}' has an output column without a name; add a column alias")
                    if (!columnLabels.add(label.toLowerCase(Locale.ROOT))) {
                        throw new IllegalArgumentException("Query '${schema}.${name}' has duplicate output column label '${label}'; use unique aliases")
                    }
                    String typeName = metadata.getColumnTypeName(index)
                    if (!typeName?.trim()) typeName = 'JDBC_TYPE_' + metadata.getColumnType(index)
                    int nullable = metadata.isNullable(index)
                    rows << [table_catalog: catalogName, table_schema: schema, table_name: name,
                             column_name: label, underlying_data_type: typeName,
                             data_type: typeName, data_length: metadata.getPrecision(index),
                             data_precision: metadata.getPrecision(index), data_scale: metadata.getScale(index),
                             is_nullable: nullable != ResultSetMetaData.columnNoNulls,
                             ordinal_position: index.toString(), comment: null]
                }
            } finally {
                results?.close()
                statement?.close()
            }
        }
        rows
    }

}
