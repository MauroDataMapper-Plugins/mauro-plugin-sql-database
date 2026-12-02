package org.maurodata.plugin.sql.database.cli

import picocli.CommandLine

/** Shared Picocli entry point so quiet logging starts before Micronaut initialization. */
class SQLCommandLine {
    static void execute(Class<? extends Runnable> commandType, String[] args) {
        SQLRunLogging.configure(null, args?.contains('--quiet'))
        int exitCode = new CommandLine(commandType).execute(args)
        if (exitCode != 0) System.exit(exitCode)
    }
}
