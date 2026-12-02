package org.maurodata.plugin.sql.database.cli

import picocli.CommandLine
import picocli.CommandLine.Command

/** Top-level command for the standalone SQL database cataloguer. */
@Command(name = 'mauro-plugin-sql-database', description = [
    'Catalogue metadata from SQL Server, Oracle, Databricks, or CSV sources.',
    'Use the shared catalogue command with named typed connections.'
], subcommands = [SourceCatalogueCommand],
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
