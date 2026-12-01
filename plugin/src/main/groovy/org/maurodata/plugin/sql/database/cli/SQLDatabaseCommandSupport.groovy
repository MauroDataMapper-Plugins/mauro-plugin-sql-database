package org.maurodata.plugin.sql.database.cli

import picocli.CommandLine.Option

/** Shared database-cataloguing options used by each dialect command. */
abstract class SQLDatabaseCommandSupport extends SQLCommandSupport {
    @Option(names = ['--catalog-as-datamodel'], description = 'Import the database catalog as a DataModel; otherwise import schemas as DataModels.', order = 5)
    Boolean catalogAsDataModel = true

    @Option(names = ['--include-views'], negatable = true,
        description = 'Include views in the catalogue; disabled by default because reading them may be resource-intensive.',
        defaultValue = 'false', order = 25)
    Boolean includeViews = false
}
