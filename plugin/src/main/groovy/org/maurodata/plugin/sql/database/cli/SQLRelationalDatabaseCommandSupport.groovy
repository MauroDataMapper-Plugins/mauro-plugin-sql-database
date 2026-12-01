package org.maurodata.plugin.sql.database.cli

import picocli.CommandLine.Option

/** Connection options shared by SQL Server and Oracle. */
abstract class SQLRelationalDatabaseCommandSupport extends SQLDatabaseCommandSupport {
    @Option(names = ['--host'], description = 'Database host (default: localhost)', order = 6)
    String databaseHost

    @Option(names = ['--port'], description = 'Database port (default: 1433 for SQL Server, 1521 for Oracle)', order = 7)
    Integer databasePort

    @Option(names = ['-d', '--database'], description = 'Database, service, or PDB name(s) to connect to; repeat to import more than one.', required = true, order = 1)
    List<String> databaseNames = []

    @Option(names = ['-u', '--username'], description = 'Database login username, when required by the authentication method', order = 8)
    String username

    @Option(names = ['-p', '--password'], description = 'Database login password, when required by the authentication method', order = 9)
    String password

    protected abstract String getDatabaseProductLabel()

    protected abstract int getDefaultDatabasePort()

    @Override
    protected String getSourceDescription() {
        "${databaseProductLabel} database/service ${databaseNames?.join(', ')} at ${databaseHost ?: 'localhost'}:${databasePort ?: defaultDatabasePort}"
    }
}
