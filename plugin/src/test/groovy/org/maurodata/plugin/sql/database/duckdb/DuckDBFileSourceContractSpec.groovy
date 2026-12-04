package org.maurodata.plugin.sql.database.duckdb

import org.maurodata.plugin.sql.database.source.LookupSourceRuntime
import org.maurodata.plugin.sql.database.sqlserver.SQLServerSQLDatabaseDomain
import org.maurodata.plugin.sql.database.source.SQLSourceConnectionFactory
import org.maurodata.plugin.sql.database.source.SourceConnectionDefinition
import org.maurodata.plugin.sql.database.SQLDatabaseDomainImporter
import spock.lang.Specification
import spock.lang.TempDir

import javax.sql.DataSource
import java.nio.file.Files
import java.nio.file.Path
import java.sql.Connection
import java.sql.DriverManager
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.maurodata.plugin.sql.database.source.LookupSourceRuntime

class DuckDBFileSourceContractSpec extends Specification {

    @TempDir Path directory

    def 'shared importer catalogues the file adapter through the normal database harness'() {
        given:
        Path sourcePath = directory.resolve('harness-source')
        Files.createDirectories(sourcePath.resolve('clinical'))
        List<String> rows = ['order_id,status_code,event_date']
        (1..12).each { int index -> rows << "${index},${index % 2 == 1 ? 'A' : 'B'},2020-01-${String.format('%02d', index)}" }
        Files.writeString(sourcePath.resolve('clinical/orders.csv'), rows.join('\n') + '\n')
        SourceConnectionDefinition definition = new SourceConnectionDefinition('harness', 'file', [path: sourcePath.toString()])
        DuckDBFileSQLDatabaseDomain domain = (DuckDBFileSQLDatabaseDomain) SQLSourceConnectionFactory.createDomain(definition)
        Map<String, Object> parameters = SQLSourceConnectionFactory.datasourceParameters(definition)
        parameters.putAll([
            databaseNames: ['harness'], catalogAsDataModel: true, schemaNames: [], excludeSchemaNames: [],
            excludeTablesLike: [], includeTablesLike: [], includeViews: false,
            enumGivenAdornment: ['_code'], enumIgnoreColumn: [], enumIgnoreColumnLike: [], enumLookupRules: []
        ])
        DataSource dataSource = domain.getDatasource(parameters, 'harness')

        when:
        def models = new SQLDatabaseDomainImporter(domain, parameters).importDomain(dataSource, 'harness')
        def tables = models.first().dataClasses.find { it.label == 'Clinical' }.dataClasses

        then:
        models.size() == 1
        models.first().dataClasses*.label == ['Clinical']
        tables*.label == ['Orders']
        tables.first().dataElements*.label.sort() == ['Event_Date', 'Order_Id', 'Status_Code']
        tables.first().dataElements.find { it.label == 'Order_Id' }.summaryMetadata
        tables.first().dataElements.find { it.label == 'Event_Date' }.summaryMetadata
        tables.first().dataElements.every { it.minMultiplicity == 0 }
        tables.first().dataElements.find { it.label == 'Status_Code' }.dataType.label == 'Orders.Status_Code'
        tables.first().dataElements.find { it.label == 'Status_Code' }.metadata.find { it.key == 'max_string_length' }.value == '1'

        cleanup:
        if (dataSource != null) dataSource.close()
    }

    def 'summary histograms can be disabled while quality scores and internal min max values remain available'() {
        given:
        Path sourcePath = directory.resolve('no-summary-source')
        Files.createDirectories(sourcePath.resolve('clinical'))
        Files.writeString(sourcePath.resolve('clinical/orders.csv'),
            'order_id,status_code,event_date\n1,A,2020-01-01\n2,A,2020-01-02\n3,B,2020-01-03\n4,B,2020-01-04\n')
        SourceConnectionDefinition definition = new SourceConnectionDefinition('source', 'file', [path: sourcePath.toString()])
        DuckDBFileSQLDatabaseDomain domain = (DuckDBFileSQLDatabaseDomain) SQLSourceConnectionFactory.createDomain(definition)
        Map<String, Object> parameters = SQLSourceConnectionFactory.datasourceParameters(definition)
        parameters.putAll([
            databaseNames: ['source'], catalogAsDataModel: true, schemaNames: [], excludeSchemaNames: [],
            excludeTablesLike: [], includeTablesLike: [], includeViews: false,
            enumGivenAdornment: ['_code'], enumIgnoreColumn: [], enumIgnoreColumnLike: [], enumLookupRules: [],
            generateSummaryMetadata: false
        ])
        DataSource dataSource = domain.getDatasource(parameters, 'source')

        when:
        def models = new SQLDatabaseDomainImporter(domain, parameters).importDomain(dataSource, 'source')
        def table = models.first().dataClasses.find { it.label == 'Clinical' }.dataClasses.first()
        def orderId = table.dataElements.find { it.label == 'Order_Id' }
        def statusCode = table.dataElements.find { it.label == 'Status_Code' }

        then:
        table.summaryMetadata.empty
        table.dataElements.every { it.summaryMetadata.empty }
        orderId.metadata.find { it.key == 'min_value' }.value == '1'
        orderId.metadata.find { it.key == 'max_value' }.value == '4'
        ['entropy', 'imbalance', 'suggestionIndex'].every { key ->
            statusCode.metadata.any { it.namespace == SQLDatabaseDomainImporter.EXPLORER_NAMESPACE && it.key == key }
        }
        statusCode.metadata.find { it.key == 'entropy' }.value == '0.5'
        statusCode.metadata.find { it.key == 'imbalance' }.value == '0.5'
        statusCode.metadata.find { it.key == 'suggestionIndex' }.value == '0.5'

        cleanup:
        if (dataSource != null) dataSource.close()
    }

    def 'shared importer maps source enumeration codes through the configured lookup source'() {
        given:
        Path sourcePath = directory.resolve('lookup-source')
        Path lookupPath = directory.resolve('lookup-reference')
        Files.createDirectories(sourcePath.resolve('clinical'))
        Files.createDirectories(lookupPath.resolve('reference'))
        Files.writeString(sourcePath.resolve('clinical/orders.csv'), 'order_id,status_code\n1,A\n2,A\n3,A\n4,B\n5,B\n6,B\n')
        Files.writeString(lookupPath.resolve('reference/status.csv'), 'code,label\nA,External Active\nB,External Blocked\n')
        Path policy = directory.resolve('policy.yaml')
        Files.writeString(policy, '''
'.*':
  orders:
    status_code:
      enumeration: true
      enumLookupTable: reference.status
      enumDisplayColumn: label
      enumCodeColumn: code
''')

        SourceConnectionDefinition sourceDefinition = new SourceConnectionDefinition('source', 'file', [path: sourcePath.toString()])
        SourceConnectionDefinition lookupDefinition = new SourceConnectionDefinition('lookup', 'file', [path: lookupPath.toString()])
        DuckDBFileSQLDatabaseDomain sourceDomain = (DuckDBFileSQLDatabaseDomain) SQLSourceConnectionFactory.createDomain(sourceDefinition)
        DuckDBFileSQLDatabaseDomain lookupDomain = (DuckDBFileSQLDatabaseDomain) SQLSourceConnectionFactory.createDomain(lookupDefinition)
        Map<String, Object> sourceParameters = SQLSourceConnectionFactory.datasourceParameters(sourceDefinition)
        Map<String, Object> lookupParameters = SQLSourceConnectionFactory.datasourceParameters(lookupDefinition)
        sourceParameters.putAll([
            databaseNames: ['source'], catalogAsDataModel: true, schemaNames: [], excludeSchemaNames: [],
            excludeTablesLike: [], includeTablesLike: [], includeViews: false,
            enumGivenAdornment: [], enumIgnoreColumn: [], enumIgnoreColumnLike: [], enumLookupRules: [],
            yamlConfigPath: policy.toString()
        ])
        DataSource sourceDataSource = sourceDomain.getDatasource(sourceParameters, 'source')
        DataSource lookupDataSource = lookupDomain.getDatasource(lookupParameters, 'lookup')
        sourceParameters.lookupSourceRuntime = new LookupSourceRuntime('lookup', lookupDomain, lookupDataSource, lookupParameters, 'lookup')

        when:
        def models = new SQLDatabaseDomainImporter(sourceDomain, sourceParameters).importDomain(sourceDataSource, 'source')
        def status = models.first().dataClasses.find { it.label == 'Clinical' }.dataClasses.first().dataElements.find { it.label == 'Status_Code' }

        then:
        status.dataType.enumerationValues.collectEntries { [(it.key): it.value] } == [A: 'External Active', B: 'External Blocked']
        status.summaryMetadata

        cleanup:
        if (lookupDataSource != null) lookupDataSource.close()
        if (sourceDataSource != null) sourceDataSource.close()
    }

    def 'file directory provides schema and relation discovery through the shared SQL dialect contract'() {
        given:
        Path sourcePath = directory.resolve('source')
        Files.createDirectories(sourcePath.resolve('clinical'))
        Files.writeString(sourcePath.resolve('clinical/orders.csv'), 'order_id,status_code\n1,A\n2,B\n')
        SourceConnectionDefinition definition = new SourceConnectionDefinition('source', 'file', [path: sourcePath.toString()])
        DuckDBFileSQLDatabaseDomain domain = (DuckDBFileSQLDatabaseDomain) SQLSourceConnectionFactory.createDomain(definition)
        DataSource dataSource = domain.getDatasource(SQLSourceConnectionFactory.datasourceParameters(definition), 'source')

        when:
        Connection connection = dataSource.connection
        def schemas = domain.queryForSchema(connection, 'source').executeQuery()
        List<String> schemaNames = []
        while (schemas.next()) schemaNames << schemas.getString('schema_name')
        schemas.close()
        def tables = domain.queryForTables(connection, 'source', [], [], [], [], false).first().executeQuery()
        List<String> relationNames = []
        while (tables.next()) relationNames << tables.getString('table_schema') + '.' + tables.getString('table_name')
        tables.close()
        boolean found = domain.relationExists(connection, 'source', 'clinical', 'orders')
        connection.close()

        then:
        schemaNames.contains('clinical')
        relationNames == ['clinical.orders']
        found

        cleanup:
        if (dataSource != null) dataSource.close()
    }

    def 'file directory maps root files to main and immediate child directories to schemas'() {
        given:
        Path sourcePath = directory.resolve('mixed-layout')
        Files.createDirectories(sourcePath.resolve('clinical'))
        Files.writeString(sourcePath.resolve('root_table.csv'), 'id\n1\n')
        Files.writeString(sourcePath.resolve('clinical/orders.tsv'), 'id\tstatus\n2\tA\n')
        SourceConnectionDefinition definition = new SourceConnectionDefinition('mixed', 'file', [path: sourcePath.toString()])
        DuckDBFileSQLDatabaseDomain domain = (DuckDBFileSQLDatabaseDomain) SQLSourceConnectionFactory.createDomain(definition)
        DataSource dataSource = domain.getDatasource(SQLSourceConnectionFactory.datasourceParameters(definition), 'mixed')

        when:
        Connection connection = dataSource.connection
        def schemas = domain.queryForSchema(connection, 'mixed').executeQuery()
        List<String> schemaNames = []
        while (schemas.next()) schemaNames << schemas.getString('schema_name')
        schemas.close()
        List<String> relations = []
        ['main.root_table', 'clinical.orders'].each { String relation ->
            String[] parts = relation.split('\\.')
            relations << (domain.relationExists(connection, 'mixed', parts[0], parts[1]) ? relation : 'missing')
        }
        connection.close()

        then:
        schemaNames.containsAll(['main', 'clinical'])
        relations == ['main.root_table', 'clinical.orders']

        cleanup:
        if (dataSource != null) dataSource.close()
    }

    def 'Parquet and delimited files are interchangeable tables, including upper case extensions and dot paths'() {
        given:
        Path parquetRoot = Files.createDirectories(directory.resolve('parquet-extract/clinical'))
        Path parquetFile = parquetRoot.resolve('orders.PARQUET')
        writeParquet(parquetFile)
        writeParquet(parquetRoot.parent.resolve('reference_codes.parquet'))
        Path csvRoot = Files.createDirectories(directory.resolve('csv-extract/clinical'))
        Files.writeString(csvRoot.resolve('orders.csv'), 'order_id,status_code\n1,A\n2,B\n')

        SourceConnectionDefinition parquetDefinition = new SourceConnectionDefinition('parquet-extract', 'file', [
            path: parquetRoot.parent.resolve('.').toString()
        ])
        SourceConnectionDefinition csvDefinition = new SourceConnectionDefinition('csv-extract', 'file', [
            path: csvRoot.parent.toString()
        ])
        DuckDBFileSQLDatabaseDomain domain = new DuckDBFileSQLDatabaseDomain()
        DataSource parquetDataSource = domain.getDatasource(SQLSourceConnectionFactory.datasourceParameters(parquetDefinition), 'parquet-extract')
        DataSource csvDataSource = domain.getDatasource(SQLSourceConnectionFactory.datasourceParameters(csvDefinition), 'csv-extract')

        when:
        Connection parquetConnection = parquetDataSource.connection
        Connection csvConnection = csvDataSource.connection
        def parquetRows = readRows(parquetConnection)
        def csvRows = readRows(csvConnection)
        String parquetType = parquetConnection.createStatement().executeQuery('SELECT typeof(order_id) FROM clinical.orders LIMIT 1').withCloseable { it.next(); it.getString(1) }
        boolean rootParquetRelation = domain.relationExists(parquetConnection, 'parquet-extract', 'main', 'reference_codes')
        parquetConnection.close()
        csvConnection.close()

        then:
        SQLSourceConnectionFactory.catalogName(parquetDefinition) == 'parquet-extract'
        parquetRows == csvRows
        parquetRows == [['1', 'A'], ['2', 'B']]
        parquetType == 'BIGINT'
        rootParquetRelation

        cleanup:
        if (parquetDataSource != null) parquetDataSource.close()
        if (csvDataSource != null) csvDataSource.close()
    }

    def 'file adapter preserves original or explicitly supplied headers and accepts ZIP inputs'() {
        given:
        Path headerless = directory.resolve('headerless.csv')
        Files.writeString(headerless, '1,A\n2,B\n')
        SourceConnectionDefinition headerDefinition = new SourceConnectionDefinition('headerless', 'file', [
            path: headerless.toString(), firstRowIsHeader: false, headers: 'record_id,status_code', detectTypes: false
        ])
        DuckDBFileSQLDatabaseDomain headerDomain = (DuckDBFileSQLDatabaseDomain) SQLSourceConnectionFactory.createDomain(headerDefinition)
        Map<String, Object> headerParameters = SQLSourceConnectionFactory.datasourceParameters(headerDefinition)
        DataSource headerDataSource = headerDomain.getDatasource(headerParameters, 'headerless')

        Path archive = directory.resolve('extracts.zip')
        ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(archive))
        zip.putNextEntry(new ZipEntry('clinical/archive_table.csv'))
        zip.write('code,label\nX,Archived\n'.bytes)
        zip.closeEntry()
        zip.putNextEntry(new ZipEntry('clinical/archive_tsv.tsv'))
        zip.write('code\tlabel\nY\tTabbed\n'.bytes)
        zip.closeEntry()
        Path parquetFile = directory.resolve('archive_table.parquet')
        writeParquet(parquetFile)
        zip.putNextEntry(new ZipEntry('clinical/archive_parquet.parquet'))
        zip.write(Files.readAllBytes(parquetFile))
        zip.closeEntry()
        zip.close()
        SourceConnectionDefinition archiveDefinition = new SourceConnectionDefinition('archive', 'file', [path: archive.toString()])
        DuckDBFileSQLDatabaseDomain archiveDomain = (DuckDBFileSQLDatabaseDomain) SQLSourceConnectionFactory.createDomain(archiveDefinition)
        DataSource archiveDataSource = archiveDomain.getDatasource(SQLSourceConnectionFactory.datasourceParameters(archiveDefinition), 'archive')

        when:
        Connection headerConnection = headerDomain.getConnection(headerDataSource, headerParameters)
        def headerResult = headerConnection.createStatement().executeQuery('SELECT record_id, status_code FROM main.headerless ORDER BY record_id')
        List<List<String>> rows = []
        while (headerResult.next()) rows << [headerResult.getString(1), headerResult.getString(2)]
        headerResult.close()
        headerConnection.close()

        Connection archiveConnection = archiveDomain.getConnection(archiveDataSource, [:])
        boolean archiveRelation = archiveDomain.relationExists(archiveConnection, 'archive', 'clinical', 'archive_table')
        boolean archiveTsvRelation = archiveDomain.relationExists(archiveConnection, 'archive', 'clinical', 'archive_tsv')
        boolean archiveParquetRelation = archiveDomain.relationExists(archiveConnection, 'archive', 'clinical', 'archive_parquet')
        def parquetArchiveRows = archiveConnection.createStatement().executeQuery('SELECT order_id, status_code FROM clinical.archive_parquet ORDER BY order_id').withCloseable {
            List<List<String>> values = []
            while (it.next()) values << [it.getString(1), it.getString(2)]
            values
        }
        archiveConnection.close()

        then:
        rows == [['1', 'A'], ['2', 'B']]
        archiveRelation
        archiveTsvRelation
        archiveParquetRelation
        parquetArchiveRows == [['1', 'A'], ['2', 'B']]

        cleanup:
        if (headerDataSource != null) headerDataSource.close()
        if (archiveDataSource != null) archiveDataSource.close()
    }

    def 'standalone TSV files are loaded with tab-separated columns'() {
        given:
        Path tsv = directory.resolve('clinical.tsv')
        Files.writeString(tsv, 'code\tlabel\nA\tActive\nB\tBlocked\n')
        SourceConnectionDefinition definition = new SourceConnectionDefinition('tsv', 'file', [path: tsv.toString()])
        DuckDBFileSQLDatabaseDomain domain = (DuckDBFileSQLDatabaseDomain) SQLSourceConnectionFactory.createDomain(definition)
        DataSource dataSource = domain.getDatasource(SQLSourceConnectionFactory.datasourceParameters(definition), 'tsv')

        when:
        Connection connection = dataSource.connection
        def results = connection.createStatement().executeQuery('SELECT code, label FROM main.clinical ORDER BY code')
        List<List<String>> rows = []
        while (results.next()) rows << [results.getString(1), results.getString(2)]
        results.close()
        connection.close()

        then:
        rows == [['A', 'Active'], ['B', 'Blocked']]

        cleanup:
        if (dataSource != null) dataSource.close()
    }

    def 'requested temp directory contains and then releases the complete DuckDB workspace'() {
        given:
        Path source = directory.resolve('temp-source.csv')
        Files.writeString(source, 'id\n1\n')
        Path selectedTempDirectory = directory.resolve('custom-temp')
        SourceConnectionDefinition definition = new SourceConnectionDefinition('temp', 'file', [path: source.toString()])
        DuckDBFileSQLDatabaseDomain domain = (DuckDBFileSQLDatabaseDomain) SQLSourceConnectionFactory.createDomain(definition)
        Map<String, Object> parameters = SQLSourceConnectionFactory.datasourceParameters(definition)
        parameters.tempDirectory = selectedTempDirectory

        when:
        DataSource dataSource = domain.getDatasource(parameters, 'temp')
        List<Path> workspaces = Files.list(selectedTempDirectory).toList()
        boolean databaseExists = Files.exists(workspaces.first().resolve('source.duckdb'))
        dataSource.close()

        then:
        databaseExists
        Files.isDirectory(selectedTempDirectory)
        Files.list(selectedTempDirectory).toList().empty
    }

    def 'directory sources reject files nested deeper than one schema level'() {
        given:
        Path source = directory.resolve('too-deep')
        Files.createDirectories(source.resolve('clinical/nested'))
        Files.writeString(source.resolve('clinical/nested/orders.csv'), 'id\n1\n')
        SourceConnectionDefinition definition = new SourceConnectionDefinition('deep', 'file', [path: source.toString()])
        DuckDBFileSQLDatabaseDomain domain = (DuckDBFileSQLDatabaseDomain) SQLSourceConnectionFactory.createDomain(definition)

        when:
        domain.getDatasource(SQLSourceConnectionFactory.datasourceParameters(definition), 'deep')

        then:
        IllegalArgumentException exception = thrown()
        exception.message.contains('deeper than one schema level')
    }

    def 'directory sources reject two interchangeable formats for the same relation'() {
        given:
        Path source = Files.createDirectory(directory.resolve('duplicate-table'))
        Files.writeString(source.resolve('orders.csv'), 'id\n1\n')
        writeParquet(source.resolve('orders.parquet'))
        SourceConnectionDefinition definition = new SourceConnectionDefinition('duplicate', 'file', [path: source.toString()])
        DuckDBFileSQLDatabaseDomain domain = new DuckDBFileSQLDatabaseDomain()

        when:
        domain.getDatasource(SQLSourceConnectionFactory.datasourceParameters(definition), 'duplicate')

        then:
        IllegalArgumentException exception = thrown()
        exception.message.contains("Multiple files map to relation 'main.orders'")
    }

    def 'ZIP sources reject entries that escape the extraction workspace'() {
        given:
        Path archive = directory.resolve('unsafe.zip')
        ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(archive))
        zip.putNextEntry(new ZipEntry('../outside.csv'))
        zip.write('id\n1\n'.bytes)
        zip.closeEntry()
        zip.close()
        Path tempRoot = directory.resolve('unsafe-temp')
        SourceConnectionDefinition definition = new SourceConnectionDefinition('unsafe', 'file', [path: archive.toString()])
        DuckDBFileSQLDatabaseDomain domain = (DuckDBFileSQLDatabaseDomain) SQLSourceConnectionFactory.createDomain(definition)
        Map<String, Object> parameters = SQLSourceConnectionFactory.datasourceParameters(definition)
        parameters.tempDirectory = tempRoot

        when:
        domain.getDatasource(parameters, 'unsafe')

        then:
        IllegalArgumentException exception = thrown()
        exception.message.contains('escapes its destination')
        Files.isDirectory(tempRoot)
        Files.list(tempRoot).toList().empty
    }

    def 'lookup source wins, absent relations fall back to source, and query filters are executed'() {
        given:
        Path sourcePath = directory.resolve('source')
        Path lookupPath = directory.resolve('lookup')
        Files.createDirectories(sourcePath.resolve('reference'))
        Files.createDirectories(lookupPath.resolve('reference'))
        Files.writeString(sourcePath.resolve('reference/status.csv'), 'code,label\nA,Source Active\nB,Source Blocked\n')
        Files.writeString(sourcePath.resolve('reference/local_only.csv'), 'code,label\nL,Local Label\n')
        Files.writeString(sourcePath.resolve('reference/broken.csv'), 'code,label\nX,Source Fallback Must Not Happen\n')
        Files.writeString(lookupPath.resolve('reference/status.csv'), 'code,label,enabled\nA,Lookup Active,true\nB,Lookup Blocked,false\n')
        Files.writeString(lookupPath.resolve('reference/broken.csv'), 'code,other\nX,Lookup Has Wrong Shape\n')

        SourceConnectionDefinition sourceDefinition = new SourceConnectionDefinition('source', 'file', [path: sourcePath.toString()])
        SourceConnectionDefinition lookupDefinition = new SourceConnectionDefinition('lookup', 'file', [path: lookupPath.toString()])
        DuckDBFileSQLDatabaseDomain sourceDomain = (DuckDBFileSQLDatabaseDomain) SQLSourceConnectionFactory.createDomain(sourceDefinition)
        DuckDBFileSQLDatabaseDomain lookupDomain = (DuckDBFileSQLDatabaseDomain) SQLSourceConnectionFactory.createDomain(lookupDefinition)
        Map<String, Object> sourceParameters = SQLSourceConnectionFactory.datasourceParameters(sourceDefinition)
        Map<String, Object> lookupParameters = SQLSourceConnectionFactory.datasourceParameters(lookupDefinition)
        DataSource sourceDataSource = sourceDomain.getDatasource(sourceParameters, 'source')
        DataSource lookupDataSource = lookupDomain.getDatasource(lookupParameters, 'lookup')
        LookupSourceRuntime resolver = new LookupSourceRuntime('lookup', lookupDomain, lookupDataSource, lookupParameters, 'lookup')
        Connection sourceConnection = sourceDomain.getConnection(sourceDataSource, sourceParameters)

        when:
        Map<String, String> external = resolver.resolve(sourceConnection, sourceDomain, 'source', 'reference.status', 'label', 'code')
        Map<String, String> fallback = resolver.resolve(sourceConnection, sourceDomain, 'source', 'reference.local_only', 'label', 'code')
        Map<String, String> filtered = resolver.resolve(sourceConnection, sourceDomain, 'source',
            'SELECT label, code FROM reference.status WHERE enabled = true', 'label', 'code')

        then:
        external == [A: 'Lookup Active', B: 'Lookup Blocked']
        fallback == [L: 'Local Label']
        filtered == [A: 'Lookup Active']

        when: 'the relation exists on the lookup source but the configured columns are wrong'
        resolver.resolve(sourceConnection, sourceDomain, 'source', 'reference.broken', 'label', 'code')

        then:
        java.sql.SQLException error = thrown()
        error.message.contains('label')

        cleanup:
        sourceConnection?.close()
        if (lookupDataSource != null) lookupDataSource.close()
        if (sourceDataSource != null) sourceDataSource.close()
    }

    def 'external lookup relations execute through their own dialect when the source dialect differs'() {
        given:
        Path lookupPath = directory.resolve('different-dialect-reference')
        Files.createDirectories(lookupPath.resolve('reference'))
        Files.writeString(lookupPath.resolve('reference/status.csv'), 'code,label\nA,External Active\n')
        SourceConnectionDefinition lookupDefinition = new SourceConnectionDefinition('lookup', 'file', [path: lookupPath.toString()])
        DuckDBFileSQLDatabaseDomain lookupDomain = (DuckDBFileSQLDatabaseDomain) SQLSourceConnectionFactory.createDomain(lookupDefinition)
        Map<String, Object> lookupParameters = SQLSourceConnectionFactory.datasourceParameters(lookupDefinition)
        DataSource lookupDataSource = lookupDomain.getDatasource(lookupParameters, 'lookup')
        LookupSourceRuntime resolver = new LookupSourceRuntime('lookup', lookupDomain, lookupDataSource, lookupParameters, 'lookup')
        SQLServerSQLDatabaseDomain sourceDialect = new SQLServerSQLDatabaseDomain()

        when:
        Map<String, String> result = resolver.resolve(null, sourceDialect, 'caboodle', 'reference.status', 'label', 'code')

        then:
        result == [A: 'External Active']

        cleanup:
        if (lookupDataSource != null) lookupDataSource.close()
    }

    def 'lookup source preserves long keys and descriptions and skips null or blank lookup rows'() {
        given:
        Path lookupPath = directory.resolve('long-lookup-reference')
        Files.createDirectories(lookupPath.resolve('reference'))
        String longCode = 'C' * 120
        String longDescription = 'Long description ' + ('meaning ' * 20)
        Files.writeString(lookupPath.resolve('reference/long_codes.csv'),
            'code,label\n' + longCode + ',' + longDescription + '\n,Null code\nBLANK,\n')
        SourceConnectionDefinition lookupDefinition = new SourceConnectionDefinition('lookup', 'file', [path: lookupPath.toString()])
        DuckDBFileSQLDatabaseDomain lookupDomain = (DuckDBFileSQLDatabaseDomain) SQLSourceConnectionFactory.createDomain(lookupDefinition)
        Map<String, Object> lookupParameters = SQLSourceConnectionFactory.datasourceParameters(lookupDefinition)
        DataSource lookupDataSource = lookupDomain.getDatasource(lookupParameters, 'lookup')
        LookupSourceRuntime resolver = new LookupSourceRuntime('lookup', lookupDomain, lookupDataSource, lookupParameters, 'lookup')

        when:
        Map<String, String> result = resolver.resolve(null, lookupDomain, 'lookup', 'reference.long_codes', 'label', 'code')

        then:
        result == [(longCode): longDescription]

        cleanup:
        if (lookupDataSource != null) lookupDataSource.close()
    }

    private static void writeParquet(Path destination) {
        Class.forName('org.duckdb.DuckDBDriver')
        String file = destination.toAbsolutePath().normalize().toString().replace("'", "''")
        Connection connection = DriverManager.getConnection('jdbc:duckdb:')
        try {
            connection.createStatement().execute("COPY (SELECT CAST(1 AS BIGINT) AS order_id, 'A' AS status_code UNION ALL SELECT CAST(2 AS BIGINT), 'B') TO '${file}' (FORMAT PARQUET)")
        } finally {
            connection.close()
        }
    }

    private static List<List<String>> readRows(Connection connection) {
        connection.createStatement().executeQuery('SELECT order_id, status_code FROM clinical.orders ORDER BY order_id').withCloseable {
            List<List<String>> rows = []
            while (it.next()) rows << [it.getString(1), it.getString(2)]
            rows
        }
    }
}
