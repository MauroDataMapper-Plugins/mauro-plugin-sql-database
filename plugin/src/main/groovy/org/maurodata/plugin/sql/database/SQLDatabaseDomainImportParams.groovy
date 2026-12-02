package org.maurodata.plugin.sql.database

import org.maurodata.plugin.importer.ImportParameters
import org.maurodata.plugin.importer.config.ImportGroupConfig
import org.maurodata.plugin.importer.config.ImportParameterConfig

import groovy.transform.AutoClone

import java.nio.file.Path

@AutoClone
class SQLDatabaseDomainImportParams extends ImportParameters {

    /** Optional observer used by command-line clients to collect run-level lookup details. */
    SQLDatabaseImportObserver runObserver

    @ImportParameterConfig(displayName = 'Generate summary metadata', order = 14, optional = true,
        group = @ImportGroupConfig(name = 'Source', order = 1),
        description = ['Generate enumeration and date/numeric summary histograms; quality scores are retained when disabled'])
    Boolean generateSummaryMetadata = true

    @ImportParameterConfig(displayName = 'Temporary directory', order = 15, optional = true,
        group = @ImportGroupConfig(name = 'Source', order = 1),
        description = ['Directory for temporary and transitional files required by the selected source'])
    Path tempDirectory

    @ImportParameterConfig(
        displayName = 'Enumeration lookup rules',
        order = 9,
        optional = true,
        group = @ImportGroupConfig(name = 'Source', order = 1),
        description = ['Repeatable mapping from schema/table/column regex selectors to display,value,lookup table or SELECT/WITH query'])
    List<String> enumLookupRules = []

    @ImportParameterConfig(displayName = 'Vendor-targeted YAML import configuration', order = 12, optional = true,
        group = @ImportGroupConfig(name = 'Source', order = 1),
        description = ['Path to a YAML policy file written for the selected database vendor'])
    String yamlConfigPath

    @ImportParameterConfig(
        displayName = 'Catalog (Database, Service Name) Name(s)',
        description = [
            'A list of the databases/service names/catalogs to connect to, the name will be used as the DataModel name',
            'unless the DataModel name option is supplied.',
            'If multiple names supplied then DataModel name will be ignored and the database/service name/catalog name will be used as the DataModel name,',
            'and the same authentication will be used for all named databases/service name/catalogs.'],
        order = 1,
        group = @ImportGroupConfig(
            name = 'Source',
            order = 1
        ))
    List<String> databaseNames=[]

    @ImportParameterConfig(
        displayName = 'Import catalog (database, service name) as datamodel',
        order = 2,
        optional = true,
        group = @ImportGroupConfig(
            name = 'Source',
            order = 1
        ),
        description = ['Import catalogs (databases, service names) as datamodels (alternative is to import schemas as datamodels']
    )
    Boolean catalogAsDataModel = true

    @ImportParameterConfig(
        displayName = 'Include views',
        order = 13,
        optional = true,
        group = @ImportGroupConfig(
            name = 'Source',
            order = 1
        ),
        description = ['Include database views in the catalogue. Disabled by default because querying views for metadata and summaries can be resource-intensive.']
    )
    Boolean includeViews = false

    @ImportParameterConfig(
        displayName = 'Schemas',
        order = 3,
        optional = true,
        group = @ImportGroupConfig(
            name = 'Source',
            order = 1
        ),
        description = ['The schema(s) to be imported']
    )
    List<String> schemaNames = []

    @ImportParameterConfig(
        displayName = 'Excluded schemas',
        order = 4,
        optional = true,
        group = @ImportGroupConfig(
            name = 'Source',
            order = 1
        ),
        description = ['The schema(s) to be excluded from the import']
    )
    List<String> excludeSchemaNames = []

    @ImportParameterConfig(
        displayName = 'Excluded table namespaces',
        order = 5,
        optional = true,
        group = @ImportGroupConfig(
            name = 'Source',
            order = 1
        ),
        description = ['Exclude tables like these names, if specified']
    )
    List<String> excludeTablesLike = []

    @ImportParameterConfig(
        displayName = 'Included tables',
        order = 6,
        optional = true,
        group = @ImportGroupConfig(
            name = 'Source',
            order = 1
        ),
        description = ['Only import tables like these names, if specified']
    )
    List<String> includeTablesLike = []

    @ImportParameterConfig(
        displayName = 'Enumeration given adornment',
        order = 8,
        optional = true,
        group = @ImportGroupConfig(
            name = 'Source',
            order = 1
        ),
        description = ['Adornment added to a column to denote it holds enumerable code values. e.g. _IND _TZ']
    )
    List<String> enumGivenAdornment = []

    @ImportParameterConfig(
        displayName = 'Enumeration ignore columns',
        order = 10,
        optional = true,
        group = @ImportGroupConfig(
            name = 'Source',
            order = 1
        ),
        description = ['Exact match of column names to ignore when detecting enumerations. e.g. Resource Resource_Cd']
    )
    List<String> enumIgnoreColumn = []

    @ImportParameterConfig(
        displayName = 'Enumeration ignore columns like',
        order = 11,
        optional = true,
        group = @ImportGroupConfig(
            name = 'Source',
            order = 1
        ),
        description = ['Match using LIKE of column names to ignore when detecting enumerations. e.g. columns may identify someone such as Prsnl Pathologist']
    )
    List<String> enumIgnoreColumnLike = []
}
