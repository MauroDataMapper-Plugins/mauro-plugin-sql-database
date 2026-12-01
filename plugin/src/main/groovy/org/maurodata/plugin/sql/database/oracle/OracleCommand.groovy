package org.maurodata.plugin.sql.database.oracle

import org.maurodata.domain.datamodel.DataModel

import groovy.transform.CompileStatic
import io.micronaut.context.ApplicationContext
import org.maurodata.plugin.sql.database.cli.SQLRelationalDatabaseCommandSupport
import org.maurodata.plugin.sql.database.cli.SQLCommandLine
import org.maurodata.plugin.sql.database.cli.SQLRunSummary
import picocli.CommandLine.Command
import picocli.CommandLine.Option


@Command(name = 'oracle', aliases = ['mauro-plugin-database-oracle'], description = 'Extract metadata from Oracle',
    mixinStandardHelpOptions = true, showAtFileInUsageHelp = true, usageHelpWidth = 180,
    sortOptions = true, sortSynopsis = false)
@CompileStatic
class OracleCommand extends SQLRelationalDatabaseCommandSupport {

    @Option(names = ['-s', '--schema'], description = 'Schema name(s) to import', order = 10)
    List<String> schemaNames = []

    @Option(names = ['-r', '--excluded-schemas'], description = 'Schema name(s) to exclude', order = 11)
    List<String> excludeSchemaNames = []

    @Option(names = ['-e', '--excluded-tables'], description = 'Ignore table names like', order = 12)
    List<String> excludeTablesLike

    @Option(names = ['--included-tables'], description = 'Include table names like', order = 13)
    List<String> includeTablesLike

    @Option(names = ['-l', '--enum-lookup-adornment'], description = 'Adornment added to a column to denote it holds enumerable code values that may be looked up in a look up table to retrieve corresponding display names', order = 14)
    List<String> enumLookupAdornment

    @Option(names = ['-g', '--enum-given-adornment'], description = 'Adornment added to a column to denote it holds enumerable code values', order = 15)
    List<String> enumGivenAdornment

    @Option(names = ['-q', '--enum-lookup-table'], description = 'Enumeration display value lookup table details to look up display values for a column value via a lookup table. In the form of a comma list: <display>,<value>,<schema|table|view>. e.g. display,code_value,reference.code_value', order = 16)
    String enumLookupTable

    @Option(names = ['-i', '--enum-ignore-column'], description = 'Exact match of column names to ignore when detecting enumerations', order = 17)
    List<String> enumIgnoreColumn

    @Option(names = ['-j', '--enum-ignore-column-like'], description = 'Match using LIKE of column names to ignore when detecting enumerations', order = 18)
    List<String> enumIgnoreColumnLike

    @Option(names = ['--yaml-config'], description = 'Vendor-targeted YAML import policy file', order = 19)
    String yamlConfigPath

    static void main(final String[] args) throws Throwable {
        SQLCommandLine.execute(OracleCommand, args)
    }

    @Override
    protected List<DataModel> importDataModels(ApplicationContext applicationContext, SQLRunSummary runSummary) {
        final OracleImportParams serverImportParams = new OracleImportParams(
            databaseHost: databaseHost,
            databasePort: databasePort,
            username: username,
            password: password,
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
            runObserver: runSummary
        )
        OracleDatabaseDomainDataModelImporter importer = applicationContext.getBean(OracleDatabaseDomainDataModelImporter)
        importer.importDomain(serverImportParams)
    }

    @Override
    protected String getDatabaseProductLabel() { 'Oracle service/PDB' }

    @Override
    protected int getDefaultDatabasePort() { 1521 }
}
