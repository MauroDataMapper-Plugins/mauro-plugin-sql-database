package org.maurodata.plugin.sql.database.cli

import picocli.CommandLine.Option

/** Shared database-cataloguing options used by the catalogue command. */
abstract class SQLDatabaseCommandSupport extends SQLCommandSupport {
    @Option(names = ['--catalog-as-datamodel'], description = 'Import the database catalog as a DataModel; otherwise import schemas as DataModels.', order = 6)
    Boolean catalogAsDataModel = true

    @Option(names = ['--enum-lookup-rule'], description = [
        'Repeatable lookup mapping: [schema=<regex>;][table=<regex>;]column=<regex>=>display,value,schema.table or display,value,SELECT/WITH query.',
        'Selectors are case-insensitive whole-name regular expressions. Omit schema or table to match any; use \\; for a literal semicolon and quote the complete value in the shell.'
    ], order = 19)
    List<String> enumLookupRules = []

    @Option(names = ['--include-views'], negatable = true,
        description = 'Include views in the catalogue; disabled by default because reading them may be resource-intensive.',
        defaultValue = 'false', order = 25)
    Boolean includeViews = false

    @Option(names = ['--include-query-source-code'],
        description = 'Include originating SQL as source_code metadata for query sources; off by default.', order = 29)
    boolean includeQuerySourceCode
}
