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
import picocli.CommandLine.Command
import picocli.CommandLine.Option

import javax.sql.DataSource
import java.io.Closeable

/** Shared CLI entry point selecting a typed source from connections YAML. */
@Command(name = 'catalogue', description = [
    'Catalogue a named SQL Server, Oracle, Databricks, or DuckDB-backed CSV source from connections YAML.',
    'Secrets may be literal YAML values or environment-variable references; see README for the YAML syntax.',
    'Use --enum-lookup-source to search another named connection before falling back to the source.',
    'Example: catalogue --connections connections.yaml --source caboodle --enum-lookup-source reference -o catalogue.json'
], mixinStandardHelpOptions = true, showAtFileInUsageHelp = true, usageHelpWidth = 180,
    sortOptions = true, sortSynopsis = false)
@CompileStatic
class SourceCatalogueCommand extends SQLDatabaseCommandSupport {

    @Option(names = ['--connections'], description = 'YAML file containing named typed connections; settings are validated by source type.', required = true, order = 1)
    String connectionsPath

    @Option(names = ['--source'], description = 'Name of the source connection to catalogue.', required = true, order = 2)
    String sourceName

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

    private SourceConnectionDefinition selectedSource

    static void main(String[] args) throws Throwable {
        SQLCommandLine.execute(SourceCatalogueCommand, args)
    }

    @Override
    protected List<DataModel> importDataModels(ApplicationContext applicationContext, SQLRunSummary runSummary) {
        SourceConnectionsConfig connections = SourceConnectionsConfig.load(connectionsPath)
        selectedSource = connections.get(sourceName)
        if (enumLookupSourceName) connections.get(enumLookupSourceName)
        SQLDatabaseDomain domain = SQLSourceConnectionFactory.createDomain(selectedSource)
        String catalogName = SQLSourceConnectionFactory.catalogName(selectedSource)
        Map<String, Object> importParameters = SQLSourceConnectionFactory.datasourceParameters(selectedSource)
        if (tempDirectory != null) importParameters.tempDirectory = tempDirectory
        LookupSourceRuntime lookupRuntime = null
        DataSource lookupDataSource = null
        DataSource dataSource = null
        try {
            if (enumLookupSourceName) {
                SourceConnectionDefinition lookupDefinition = connections.get(enumLookupSourceName)
                SQLDatabaseDomain lookupDomain = SQLSourceConnectionFactory.createDomain(lookupDefinition)
                String lookupCatalog = SQLSourceConnectionFactory.catalogName(lookupDefinition)
                Map<String, Object> lookupParameters = SQLSourceConnectionFactory.datasourceParameters(lookupDefinition)
                if (tempDirectory != null) lookupParameters.tempDirectory = tempDirectory
                lookupDataSource = lookupDomain.getDatasource(lookupParameters, lookupCatalog)
                lookupRuntime = new LookupSourceRuntime(enumLookupSourceName, lookupDomain, lookupDataSource,
                    lookupParameters, lookupCatalog)
            }
            importParameters.putAll([
                databaseNames: [catalogName],
                catalogAsDataModel: catalogAsDataModel,
                includeViews: includeViews,
                schemaNames: schemaNames,
                excludeSchemaNames: excludeSchemaNames,
                excludeTablesLike: excludeTablesLike,
                includeTablesLike: includeTablesLike,
                enumLookupRules: enumLookupRules,
                enumGivenAdornment: enumGivenAdornment,
                enumIgnoreColumn: enumIgnoreColumn,
                enumIgnoreColumnLike: enumIgnoreColumnLike,
                yamlConfigPath: yamlConfigPath,
                generateSummaryMetadata: !noGenerateSummaryMetadata,
                tempDirectory: tempDirectory,
                runObserver: runSummary,
                lookupSourceRuntime: lookupRuntime
            ])
            dataSource = domain.getDatasource(importParameters, catalogName)
            SQLDatabaseDomainImporter importer = new SQLDatabaseDomainImporter(domain, importParameters)
            importer.importDomain(dataSource, catalogName)
        } finally {
            if (lookupDataSource instanceof Closeable) ((Closeable) lookupDataSource).close()
            else if (lookupDataSource instanceof AutoCloseable) ((AutoCloseable) lookupDataSource).close()
            if (dataSource instanceof Closeable) ((Closeable) dataSource).close()
            else if (dataSource instanceof AutoCloseable) ((AutoCloseable) dataSource).close()
        }
    }

    @Override
    protected String getSourceDescription() {
        String description = selectedSource == null ? sourceName : selectedSource.name + ' (' + selectedSource.type + ')'
        "source '${description}'"
    }
}
