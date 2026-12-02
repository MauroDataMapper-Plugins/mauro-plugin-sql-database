package org.maurodata.plugin.sql.database

import org.maurodata.plugin.sql.database.databricks.DatabricksSQLDatabaseDomain
import org.maurodata.plugin.sql.database.oracle.OracleSQLDatabaseDomain
import org.maurodata.plugin.sql.database.sqlserver.SQLServerSQLDatabaseDomain
import spock.lang.Specification

import java.sql.Connection
import java.sql.PreparedStatement

class SQLDatabaseViewsSpec extends Specification {

    def 'SQL Server only prepares view discovery when views are enabled'() {
        given:
        List<String> queries = []
        Connection connection = Stub() {
            prepareStatement(_ as String) >> { String query ->
                queries << query
                Stub(PreparedStatement)
            }
        }
        SQLServerSQLDatabaseDomain domain = new SQLServerSQLDatabaseDomain()

        when:
        List<PreparedStatement> statements = domain.queryForTables(connection, 'metadata_simple', [], [], [], [], false)

        then:
        statements.size() == 1
        !queries.any { it.contains('sys.views') }

        when:
        queries.clear()
        statements = domain.queryForTables(connection, 'metadata_simple', [], [], [], [], true)

        then:
        statements.size() == 2
        queries.any { it.contains('sys.views') }
    }

    def 'Oracle only prepares ALL_VIEWS discovery when views are enabled'() {
        given:
        List<String> queries = []
        Connection connection = Stub() {
            prepareStatement(_ as String) >> { String query ->
                queries << query
                Stub(PreparedStatement)
            }
        }
        OracleSQLDatabaseDomain domain = new OracleSQLDatabaseDomain()

        when:
        List<PreparedStatement> statements = domain.queryForTables(connection, 'FREEPDB1', [], [], [], [], false)

        then:
        statements.size() == 1
        queries.size() == 1
        queries.first().contains('ALL_TABLES')

        when:
        queries.clear()
        statements = domain.queryForTables(connection, 'FREEPDB1', [], [], [], [], true)

        then:
        statements.size() == 2
        queries.any { it.contains('ALL_VIEWS') }
    }

    def 'Databricks excludes view types by default and applies table name filters'() {
        given:
        List<String> queries = []
        Connection connection = Stub() {
            prepareStatement(_ as String) >> { String query ->
                queries << query
                Stub(PreparedStatement)
            }
        }
        DatabricksSQLDatabaseDomain domain = new DatabricksSQLDatabaseDomain()

        when:
        List<PreparedStatement> statements = domain.queryForTables(connection, 'catalog', [], [], [], ['BIGGER_SAMPLE_VIEW'], false)

        then:
        statements.size() == 1
        queries.first().contains("upper(table_type) NOT LIKE '%VIEW%'")
        queries.first().contains('table_name like ?')

        when:
        queries.clear()
        domain.queryForTables(connection, 'catalog', [], [], [], [], true)

        then:
        !queries.first().contains("upper(table_type) NOT LIKE '%VIEW%'")
    }
}
