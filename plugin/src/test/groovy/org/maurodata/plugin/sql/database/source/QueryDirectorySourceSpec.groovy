package org.maurodata.plugin.sql.database.source

import org.maurodata.plugin.sql.database.duckdb.DuckDBFileSQLDatabaseDomain
import org.maurodata.plugin.sql.database.SQLDatabaseDomain
import spock.lang.Specification

import java.nio.file.Files
import javax.sql.DataSource
import java.sql.Connection
import java.sql.PreparedStatement
import java.sql.ResultSetMetaData

class QueryDirectorySourceSpec extends Specification {

    def 'loads root queries as main relations and immediate subdirectories as schemas'() {
        given:
        def root = Files.createTempDirectory('query-directory')
        Files.createDirectories(root.resolve('clinical'))
        Files.writeString(root.resolve('codes.sql'), 'select 1 as code')
        Files.writeString(root.resolve('clinical/diagnoses.sql'), 'select 2 as diagnosis_id')

        when:
        QueryDirectorySource source = QueryDirectorySource.load(root, new DuckDBFileSQLDatabaseDomain())

        then:
        source.queries.keySet() == [SQLDatabaseDomain.virtualRelationKey('main', 'codes'),
                                    SQLDatabaseDomain.virtualRelationKey('clinical', 'diagnoses')] as Set
        source.schemaRows('catalog').schema_name.toSet() == ['main', 'clinical'] as Set
        source.tableRows('catalog', [], []).collect { it.table_name } == ['diagnoses', 'codes']
        source.lineageModels.keySet() == source.queries.keySet()
        source.lineageModels[SQLDatabaseDomain.virtualRelationKey('clinical', 'diagnoses')]
            .abstractComponent.label == 'DataFlow: clinical.diagnoses'
    }

    def 'accepts SQL Server bracket identifiers using the selected dialect parser'() {
        given:
        def root = Files.createTempDirectory('sqlserver-query-directory')
        Files.writeString(root.resolve('diagnoses.sql'), 'SELECT [d].[DiagnosisId] AS [diagnosis_id] FROM [dbo].[DiagnosisFactTable] d')

        expect:
        QueryDirectorySource.load(root, new org.maurodata.plugin.sql.database.sqlserver.SQLServerSQLDatabaseDomain())
            .queries.containsKey(SQLDatabaseDomain.virtualRelationKey('main', 'diagnoses'))
    }

    def 'rejects empty, unsafe, malformed and parameterized SQL with the file path'() {
        given:
        def root = Files.createTempDirectory('invalid-query-directory')
        Files.writeString(root.resolve('candidate.sql'), sql)

        when:
        QueryDirectorySource.load(root, new DuckDBFileSQLDatabaseDomain())

        then:
        IllegalArgumentException exception = thrown()
        exception.message.contains('candidate.sql')

        where:
        sql << ['', 'UPDATE records SET value = 1', 'SELECT * FROM', 'SELECT * FROM records WHERE id = ?',
                'SELECT * FROM records WHERE id = :recordId', 'SELECT * FROM records WHERE id = @recordId']
    }

    def 'does not treat placeholder-like text in strings and comments as parameters'() {
        given:
        def root = Files.createTempDirectory('literal-query-directory')
        Files.writeString(root.resolve('literal.sql'), "select '?', ':name', '@identifier' -- ? :ignored @ignored\n")

        expect:
        QueryDirectorySource.load(root, new DuckDBFileSQLDatabaseDomain()).queries.containsKey(SQLDatabaseDomain.virtualRelationKey('main', 'literal'))
    }

    def 'uses JDBC prepared-statement metadata to discover SQL aliases'() {
        given:
        def root = Files.createTempDirectory('query-metadata')
        def csvRoot = Files.createDirectory(root.resolve('file'))
        Files.writeString(csvRoot.resolve('source.csv'), 'id\n1\n')
        Files.writeString(root.resolve('labels.sql'), "select 'ok' as output_label")
        QueryDirectorySource source = QueryDirectorySource.load(root, new DuckDBFileSQLDatabaseDomain())
        def dialect = new DuckDBFileSQLDatabaseDomain()
        def tables = source.tableRows('catalog', [], [])
        Map<String, Object> parameters = [sourcePath: csvRoot.toString(), tempDirectory: root.resolve('temp').toString(),
                                          delimitedFirstRowIsHeader: true, delimitedDetectTypes: true]
        DataSource dataSource = dialect.getDatasource(parameters, 'catalog')
        Connection connection = dialect.getConnection(dataSource, parameters)
        PreparedStatement description = connection.prepareStatement(source.queries[SQLDatabaseDomain.virtualRelationKey('main', 'labels')])

        when:
        ResultSetMetaData preparedMetadata = description.metaData
        def columns = source.columnRows(connection, dialect, 'catalog', tables)

        then:
        preparedMetadata != null
        preparedMetadata.getColumnLabel(1) == 'output_label'
        columns*.column_name == ['output_label']
        columns[0].ordinal_position == '1'

        cleanup:
        description?.close()
        connection?.close()
        (dataSource as AutoCloseable)?.close()
    }

    def 'resolves wildcard and DuckDB EXCLUDE projections from connected JDBC metadata without changing catalogue columns'() {
        given:
        def root = Files.createTempDirectory('query-wildcard-metadata')
        def fileSource = Files.createDirectory(root.resolve('file'))
        Files.writeString(fileSource.resolve('people.csv'), 'person_id,given_name,internal_code\n1,Ada,x1\n')
        Files.writeString(root.resolve('all_people.sql'), 'SELECT * FROM people')
        Files.writeString(root.resolve('public_people.sql'), 'SELECT * EXCLUDE (internal_code) FROM people')
        QueryDirectorySource source = QueryDirectorySource.load(root, new DuckDBFileSQLDatabaseDomain())
        def dialect = new DuckDBFileSQLDatabaseDomain()
        def tables = source.tableRows('catalog', [], [])
        Map<String, Object> parameters = [sourcePath: fileSource.toString(), tempDirectory: root.resolve('temp').toString(),
                                          delimitedFirstRowIsHeader: true, delimitedDetectTypes: true]
        DataSource dataSource = dialect.getDatasource(parameters, 'catalog')
        Connection connection = dialect.getConnection(dataSource, parameters)

        when:
        def columns = source.columnRows(connection, dialect, 'catalog', tables)

        then:
        columns.findAll { it.table_name == 'all_people' }*.column_name == ['person_id', 'given_name', 'internal_code']
        columns.findAll { it.table_name == 'public_people' }*.column_name == ['person_id', 'given_name']
        source.lineageAnalyses[SQLDatabaseDomain.virtualRelationKey('main', 'all_people')].outputs*.name ==
            ['person_id', 'given_name', 'internal_code']
        source.lineageAnalyses[SQLDatabaseDomain.virtualRelationKey('main', 'all_people')].outputs*.sourceColumns ==
            [['people.person_id'], ['people.given_name'], ['people.internal_code']]
        source.lineageAnalyses[SQLDatabaseDomain.virtualRelationKey('main', 'public_people')].outputs*.name ==
            ['person_id', 'given_name']
        source.lineageAnalyses[SQLDatabaseDomain.virtualRelationKey('main', 'public_people')].warnings.isEmpty()
        source.lineageModels[SQLDatabaseDomain.virtualRelationKey('main', 'all_people')].analysisView().outputs*.name ==
            ['person_id', 'given_name', 'internal_code']
        source.lineageModels[SQLDatabaseDomain.virtualRelationKey('main', 'all_people')].analysisView().outputs.every { Map<String, Object> output ->
            !output.wildcard
        }

        cleanup:
        connection?.close()
        (dataSource as AutoCloseable)?.close()
    }
}
