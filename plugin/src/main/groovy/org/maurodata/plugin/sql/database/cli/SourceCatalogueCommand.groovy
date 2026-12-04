package org.maurodata.plugin.sql.database.cli

import groovy.transform.CompileStatic
import io.micronaut.context.ApplicationContext
import org.maurodata.domain.datamodel.DataModel
import org.maurodata.plugin.sql.database.SQLDatabaseDomain
import org.maurodata.plugin.sql.database.SQLDatabaseDomainImporter
import org.maurodata.plugin.sql.database.source.SQLSourceConnectionFactory
import org.maurodata.plugin.sql.database.source.LookupSourceRuntime
import org.maurodata.plugin.sql.database.source.SourceConnectionDefinition
import org.maurodata.plugin.sql.database.source.SourceConnectionsConfig
import org.maurodata.plugin.sql.database.source.QueryDirectorySource
import picocli.CommandLine.Command
import picocli.CommandLine.Option

import javax.sql.DataSource
import java.io.Closeable

/** Shared CLI entry point selecting a typed source from connections YAML. */
@Command(name = 'catalogue', description = [
    'Catalogue one or more named SQL Server, Oracle, Databricks, tabular file, or query-directory sources from connections YAML.',
    'Secrets may be literal YAML values or environment-variable references; see README for the YAML syntax.',
    'Use --enum-lookup-source to search another named connection before falling back to the source.',
    'Example: catalogue --connections connections.yaml --source caboodle --source extracts --output catalogue.json --output-model-structure VERSIONED_FOLDER'
], mixinStandardHelpOptions = true, showAtFileInUsageHelp = true, usageHelpWidth = 180,
    sortOptions = true, sortSynopsis = false)
@CompileStatic
class SourceCatalogueCommand extends SQLDatabaseCommandSupport {

    private SourceConnectionsConfig loadedConnections
    private Map<String, QueryDirectorySource> loadedQuerySources = [:]

    @Option(names = ['--connections'], description = 'YAML file containing named typed connections; settings are validated by source type.', required = true, order = 1)
    String connectionsPath

    @Option(names = ['--source'], description = 'Name of a source connection to catalogue; repeat to combine sources.', required = true, order = 2)
    List<String> sourceNames = []

    @Option(names = ['--enum-lookup-source'], description = 'Optional named connection searched first for enumeration lookup relations.', order = 3)
    String enumLookupSourceName

    @Option(names = ['-s', '--schema'], description = 'Schema name(s) to import.', order = 10)
    List<String> schemaNames = []

    @Option(names = ['-r', '--excluded-schemas'], description = 'Schema name(s) to exclude.', order = 11)
    List<String> excludeSchemaNames = []

    @Option(names = ['-e', '--excluded-tables'], description = 'Exclude table names containing these values.', order = 12)
    List<String> excludeTablesLike = []

    @Option(names = ['--included-tables'], description = 'Include only table names containing these values.', order = 13)
    List<String> includeTablesLike = []

    @Option(names = ['-g', '--enum-given-adornment'], description = 'Column suffixes that identify enumeration values.', order = 14)
    List<String> enumGivenAdornment = []

    @Option(names = ['-i', '--enum-ignore-column'], description = 'Exact column names excluded from enumeration detection.', order = 15)
    List<String> enumIgnoreColumn = []

    @Option(names = ['-j', '--enum-ignore-column-like'], description = 'Column name fragments excluded from enumeration detection.', order = 16)
    List<String> enumIgnoreColumnLike = []

    @Option(names = ['--yaml-config'], description = 'Vendor-targeted YAML import policy file.', order = 17)
    String yamlConfigPath

    static void main(String[] args) throws Throwable {
        SQLCommandLine.execute(SourceCatalogueCommand, args)
    }

    @Override
    protected void validateBeforeStarting() {
        if (!sourceNames) throw new IllegalArgumentException('At least one --source connection is required')
        if (sourceNames.toSet().size() != sourceNames.size()) {
            throw new IllegalArgumentException('Each --source connection may be specified only once')
        }
        if (outputModelStructure?.equalsIgnoreCase('DATA_MODEL') &&
            (sourceNames.size() > 1 || catalogAsDataModel == false)) {
            throw new IllegalArgumentException('This import could produce multiple DataModels; use --output-model-structure VERSIONED_FOLDER')
        }
        loadedConnections = SourceConnectionsConfig.load(connectionsPath)
        loadedQuerySources = [:]
        for (String sourceName : sourceNames) validateSourceDefinition(loadedConnections.get(sourceName), loadedConnections)
        if (enumLookupSourceName) validateSourceDefinition(loadedConnections.get(enumLookupSourceName), loadedConnections)
    }

    @Override
    protected List<DataModel> importDataModels(ApplicationContext applicationContext, SQLRunSummary runSummary) {
        SourceConnectionsConfig connections = loadedConnections ?: SourceConnectionsConfig.load(connectionsPath)
        List<SourceConnectionDefinition> sources = sourceNames.collect { String name -> connections.get(name) }
        SourceConnectionDefinition lookupDefinition = enumLookupSourceName ? connections.get(enumLookupSourceName) : null
        LookupSourceRuntime lookupRuntime = null
        DataSource lookupDataSource = null
        List<DataModel> allDataModels = []
        try {
            if (lookupDefinition != null) {
                SourceConnectionDefinition lookupDatabaseDefinition = databaseDefinition(lookupDefinition, connections)
                SQLDatabaseDomain lookupDomain = SQLSourceConnectionFactory.createDomain(lookupDatabaseDefinition)
                QueryDirectorySource lookupQueries = querySource(lookupDefinition, lookupDatabaseDefinition, lookupDomain)
                if (lookupQueries != null) lookupDomain.virtualRelations = lookupQueries.queries
                String lookupCatalog = SQLSourceConnectionFactory.catalogName(lookupDatabaseDefinition)
                Map<String, Object> lookupParameters = SQLSourceConnectionFactory.datasourceParameters(lookupDatabaseDefinition)
                if (tempDirectory != null) lookupParameters.tempDirectory = tempDirectory
                lookupDataSource = lookupDomain.getDatasource(lookupParameters, lookupCatalog)
                lookupRuntime = new LookupSourceRuntime(enumLookupSourceName, lookupDomain, lookupDataSource,
                    lookupParameters, lookupCatalog)
            }
            sources.each { SourceConnectionDefinition source ->
                SourceConnectionDefinition databaseDefinition = databaseDefinition(source, connections)
                SQLDatabaseDomain domain = SQLSourceConnectionFactory.createDomain(databaseDefinition)
                QueryDirectorySource queryDirectory = querySource(source, databaseDefinition, domain)
                if (queryDirectory != null) domain.virtualRelations = queryDirectory.queries
                String catalogName = SQLSourceConnectionFactory.catalogName(databaseDefinition)
                Map<String, Object> importParameters = SQLSourceConnectionFactory.datasourceParameters(databaseDefinition)
                importParameters.putAll([
                    databaseNames: [catalogName],
                    catalogAsDataModel: catalogAsDataModel,
                    includeViews: includeViews,
                    schemaNames: schemaNames,
                    excludeSchemaNames: excludeSchemaNames,
                    excludeTablesLike: excludeTablesLike,
                    includeTablesLike: includeTablesLike,
                    includeQuerySourceCode: includeQuerySourceCode,
                    enumLookupRules: enumLookupRules,
                    enumGivenAdornment: enumGivenAdornment,
                    enumIgnoreColumn: enumIgnoreColumn,
                    enumIgnoreColumnLike: enumIgnoreColumnLike,
                    yamlConfigPath: yamlConfigPath,
                    generateSummaryMetadata: !noGenerateSummaryMetadata,
                    tempDirectory: tempDirectory,
                    runObserver: runSummary,
                    lookupSourceRuntime: lookupRuntime,
                    runSourceName: sources.size() > 1 ? source.name : null
                ])
                if (queryDirectory != null) importParameters.queryDirectorySource = queryDirectory
                DataSource dataSource = null
                try {
                    dataSource = domain.getDatasource(importParameters, catalogName)
                    SQLDatabaseDomainImporter importer = new SQLDatabaseDomainImporter(domain, importParameters)
                    allDataModels.addAll(importer.importDomain(dataSource, catalogName))
                } finally {
                    closeDataSource(dataSource)
                }
            }
            allDataModels
        } finally {
            closeDataSource(lookupDataSource)
        }
    }

    private static SourceConnectionDefinition databaseDefinition(SourceConnectionDefinition source, SourceConnectionsConfig connections) {
        if (source.type != 'query') return source
        SQLSourceConnectionFactory.validateSettings(source)
        String connectionName = source.settings.connection?.toString()
        SourceConnectionDefinition database = connections.get(connectionName)
        if (database.type in ['query']) throw new IllegalArgumentException("Query source '${source.name}' must reference a database or file connection, not another query source")
        database
    }

    private void validateSourceDefinition(SourceConnectionDefinition source, SourceConnectionsConfig connections) {
        SourceConnectionDefinition database = databaseDefinition(source, connections)
        SQLDatabaseDomain domain = SQLSourceConnectionFactory.createDomain(database)
        if (source.type == 'query') loadedQuerySources[source.name] = QueryDirectorySource.load(source.settings.path, domain)
    }

    private QueryDirectorySource querySource(SourceConnectionDefinition source,
                                             SourceConnectionDefinition database,
                                             SQLDatabaseDomain dialect) {
        if (source.type != 'query') return null
        loadedQuerySources[source.name] ?: QueryDirectorySource.load(source.settings.path, dialect)
    }

    private static void closeDataSource(DataSource dataSource) {
        if (dataSource instanceof Closeable) ((Closeable) dataSource).close()
        else if (dataSource instanceof AutoCloseable) ((AutoCloseable) dataSource).close()
    }

    @Override
    protected String getSourceDescription() {
        "source(s) '${sourceNames?.join(', ')}'"
    }
}
