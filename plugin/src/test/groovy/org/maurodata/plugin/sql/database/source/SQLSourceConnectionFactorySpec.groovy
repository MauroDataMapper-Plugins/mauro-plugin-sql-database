package org.maurodata.plugin.sql.database.source

import org.maurodata.plugin.sql.database.databricks.DatabricksSQLDatabaseDomain
import org.maurodata.plugin.sql.database.oracle.OracleSQLDatabaseDomain
import org.maurodata.plugin.sql.database.sqlserver.SQLServerSQLDatabaseDomain
import spock.lang.Specification

class SQLSourceConnectionFactorySpec extends Specification {

    def 'builds typed parameters for each SQL dialect without accepting raw connection properties'() {
        expect:
        SQLSourceConnectionFactory.createDomain(connection('sqlserver',
            [database: 'Caboodle', host: 'sql.example.org', port: 1433, username: 'reader', password: 'literal'])) instanceof SQLServerSQLDatabaseDomain
        SQLSourceConnectionFactory.datasourceParameters(connection('sqlserver',
            [database: 'Caboodle', host: 'sql.example.org', port: 1433, username: 'reader', password: 'literal'])) ==
            [databaseHost: 'sql.example.org', databasePort: 1433, username: 'reader', password: 'literal']
        SQLSourceConnectionFactory.createDomain(connection('oracle',
            [service: 'FREEPDB1', host: 'oracle.example.org'])) instanceof OracleSQLDatabaseDomain
        SQLSourceConnectionFactory.createDomain(connection('databricks',
            [catalog: 'main', host: 'adb.example.org', httpPath: '/sql/warehouse', accessToken: 'token'])) instanceof DatabricksSQLDatabaseDomain
    }

    def 'maps type-specific database names and validates settings'() {
        expect:
        SQLSourceConnectionFactory.catalogName(connection('sqlserver', [database: 'Caboodle'])) == 'Caboodle'
        SQLSourceConnectionFactory.catalogName(connection('oracle', [service: 'FREEPDB1'])) == 'FREEPDB1'
        SQLSourceConnectionFactory.catalogName(connection('databricks', [catalog: 'main', host: 'adb.example.org', httpPath: '/sql/warehouse', accessToken: 'secret'])) == 'main'
        SQLSourceConnectionFactory.datasourceParameters(connection('databricks', [host: 'adb.example.org', catalog: 'main', httpPath: '/sql/warehouse', accessToken: 'secret'])) ==
            [databaseHost: 'adb.example.org', serverHostname: 'adb.example.org', port: 443, httpPath: '/sql/warehouse', defaultSchema: null, ssl: null, accessToken: 'secret']
        SQLSourceConnectionFactory.datasourceParameters(connection('duckdb-csv', [path: './extracts', firstRowIsHeader: false, headers: 'id,name'])) ==
            [sourcePath: './extracts', csvFirstRowIsHeader: false, csvDetectTypes: true, csvHeaders: 'id,name']

        when:
        SQLSourceConnectionFactory.datasourceParameters(connection('databricks',
            [catalog: 'main', url: 'jdbc:databricks://host']))

        then:
        thrown(IllegalArgumentException)
    }

    def 'reports required dialect settings before constructing a datasource'() {
        when:
        SQLSourceConnectionFactory.createDomain(connection('databricks', [catalog: 'main', host: 'adb.example.org', httpPath: '/sql/warehouse']))

        then:
        IllegalArgumentException exception = thrown()
        exception.message.contains("requires setting 'accessToken'")

        when:
        SQLSourceConnectionFactory.createDomain(connection('duckdb-csv', [:]))

        then:
        exception = thrown()
        exception.message.contains("requires setting 'path'")
    }

    private static SourceConnectionDefinition connection(String type, Map<String, Object> settings) {
        new SourceConnectionDefinition('test', type, settings)
    }
}
