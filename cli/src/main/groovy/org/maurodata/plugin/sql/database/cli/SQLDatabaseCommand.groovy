package org.maurodata.plugin.sql.database.cli

import org.maurodata.plugin.sql.database.databricks.DatabricksCommand
import org.maurodata.plugin.sql.database.oracle.OracleCommand
import picocli.CommandLine
import picocli.CommandLine.Command

/** Top-level command for the standalone SQL database cataloguer. */
@Command(name = 'mauro-plugin-sql-database', description = [
    'Catalogue metadata from supported relational databases.',
    'Choose a dialect command to see its connection options.'
], subcommands = [SQLServerCommand, OracleCommand, DatabricksCommand],
    mixinStandardHelpOptions = true, showAtFileInUsageHelp = true, usageHelpWidth = 180,
    sortOptions = true, sortSynopsis = false)
class SQLDatabaseCommand implements Runnable {
    static void main(String[] args) {
        SQLCommandLine.execute(SQLDatabaseCommand, args)
    }

    @Override
    void run() {
        new CommandLine(this).usage(System.out)
    }
}
