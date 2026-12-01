package org.maurodata.plugin.sql.database.databricks

import org.maurodata.domain.datamodel.DataModel

import groovy.transform.CompileStatic
import io.micronaut.context.ApplicationContext
import org.maurodata.plugin.sql.database.cli.SQLDatabaseCommandSupport
import org.maurodata.plugin.sql.database.cli.SQLCommandLine
import org.maurodata.plugin.sql.database.cli.SQLRunSummary
import picocli.CommandLine.Command
import picocli.CommandLine.Option


@Command(name = 'databricks', aliases = ['mauro-plugin-database-databricks'], description = 'Extract metadata from Databricks',
    mixinStandardHelpOptions = true, showAtFileInUsageHelp = true, usageHelpWidth = 180,
    sortOptions = true, sortSynopsis = false)
@CompileStatic
class DatabricksCommand extends SQLDatabaseCommandSupport {

    @Option(names = ['-c', '--catalog'], description = [
        'Catalog name(s). A name of a catalog to connect to, the catalog name will be used as the DataModel name',
        'unless the DataModel name option is supplied.',
        'If multiple names supplied then DataModel name will be ignored and the database name will be used as the DataModel name,',
        'and the same authentication will be used for all named catalogs.'], required = true, order = 1)
    List<String> databaseNames = []

    @Option(names = ['-s', '--schema'], description = 'Schema name(s) to import', order = 6)
    List<String> schemaNames = []

    @Option(names = ['-r', '--excluded-schemas'], description = 'Schema name(s) to exclude', order = 7)
    List<String> excludeSchemaNames = []

    @Option(names = ['-e', '--excluded-tables'], description = 'Ignore table names like', order = 8)
    List<String> excludeTablesLike

    @Option(names = ['--included-tables'], description = 'Include table names like', order = 9)
    List<String> includeTablesLike

    @Option(names = ['-l', '--enum-lookup-adornment'], description = 'Adornment added to a column to denote it holds enumerable code values that may be looked up in a look up table to retrieve corresponding display names', order = 10)
    List<String> enumLookupAdornment

    @Option(names = ['-g', '--enum-given-adornment'], description = 'Adornment added to a column to denote it holds enumerable code values', order = 11)
    List<String> enumGivenAdornment

    @Option(names = ['-q', '--enum-lookup-table'], description = 'Enumeration display value lookup table details to look up display values for a column value via a lookup table. In the form of a comma list: <display>,<value>,<schema|table|view>. e.g. display,code_value,reference.code_value', order = 12)
    String enumLookupTable

    @Option(names = ['-i', '--enum-ignore-column'], description = 'Exact match of column names to ignore when detecting enumerations', order = 13)
    List<String> enumIgnoreColumn

    @Option(names = ['-j', '--enum-ignore-column-like'], description = 'Match using LIKE of column names to ignore when detecting enumerations', order = 14)
    List<String> enumIgnoreColumnLike

    @Option(names = ['--yaml-config'], description = 'Vendor-targeted YAML import policy file', order = 15)
    String yamlConfigPath

    @Option(names = ['-u', '--url'], description = 'Databricks connection URL', required = true, order = 2)
    String url

    @Option(names = ['-t', '--token'], description = 'Databricks access token', defaultValue = '${env:DATABRICKS_ACCESS_TOKEN}', required = true, order = 3)
    String accessToken

    static void main(final String[] args) throws Throwable {
        SQLCommandLine.execute(DatabricksCommand, args)
    }

    @Override
    protected List<DataModel> importDataModels(ApplicationContext applicationContext, SQLRunSummary runSummary) {
        final DatabricksImportParams importParams = new DatabricksImportParams(
            databaseNames: databaseNames,
            catalogAsDataModel: catalogAsDataModel,
            includeViews: includeViews,
            schemaNames: schemaNames,
            excludeSchemaNames: excludeSchemaNames,
            excludeTablesLike: excludeTablesLike,
            includeTablesLike: includeTablesLike,
            enumLookupAdornment: enumLookupAdornment,
            enumGivenAdornment: enumGivenAdornment,
            enumIgnoreColumn: enumIgnoreColumn,
            enumIgnoreColumnLike: enumIgnoreColumnLike,
            enumLookupTable: enumLookupTable,
            yamlConfigPath: yamlConfigPath,
            url: url,
            accessToken: accessToken,
            runObserver: runSummary
        )
        DatabricksDatabaseDomainDataModelImporter importer = applicationContext.getBean(DatabricksDatabaseDomainDataModelImporter)
        importer.importDomain(importParams)
    }

    @Override
    protected String getSourceDescription() {
        "Databricks catalog(s) ${databaseNames?.join(', ')} at ${jdbcHost(url)}"
    }

    private static String jdbcHost(String jdbcUrl) {
        if (!jdbcUrl) return '(host not specified)'
        def matcher = (jdbcUrl =~ /(?i)^jdbc:[^:]+:\/\/(?:[^\/@]*@)?([^\/:;?]+)/)
        matcher.find() ? matcher.group(1) : '(host not parsed from URL)'
    }
}
