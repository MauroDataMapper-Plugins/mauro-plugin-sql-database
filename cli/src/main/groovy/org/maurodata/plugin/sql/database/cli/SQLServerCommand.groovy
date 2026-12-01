package org.maurodata.plugin.sql.database.cli

import org.maurodata.domain.datamodel.DataModel

import groovy.transform.CompileStatic
import io.micronaut.context.ApplicationContext
import org.maurodata.plugin.sql.database.sqlserver.SQLServerDatabaseDomainDataModelImporter
import org.maurodata.plugin.sql.database.sqlserver.SQLServerImportParams
import picocli.CommandLine.Command
import picocli.CommandLine.Option


@Command(name = 'sqlserver', aliases = ['mauro-plugin-database-sqlserver'], description = 'Extract metadata from SQL Server',
    mixinStandardHelpOptions = true, showAtFileInUsageHelp = true, usageHelpWidth = 180,
    sortOptions = true, sortSynopsis = false)
@CompileStatic
class SQLServerCommand extends SQLRelationalDatabaseCommandSupport {

    @Option(names = ['--authentication-scheme'], description = [
        'SQL Server authentication scheme: nativeAuthentication, ntlm, or javaKerberos.',
        'Leave unset for username/password authentication. NTLM and Java Kerberos enable integrated security.',
        'Use nativeAuthentication with --integrated-security to authenticate as the Windows identity running the CLI.'
    ], order = 10)
    String authenticationScheme

    @Option(names = ['--integrated-security'], description = 'Use SQL Server integrated security. With nativeAuthentication, uses the Windows identity running the CLI.', arity = '0..1', fallbackValue = 'true', order = 11)
    Boolean integratedSecurity

    @Option(names = ['--ssl'], description = 'Encrypt the SQL Server connection.', arity = '0..1', fallbackValue = 'true', order = 12)
    Boolean databaseSSL

    @Option(names = ['--domain'], description = 'Windows/domain name for NTLM authentication.', order = 13)
    String domain

    @Option(names = ['--server-instance'], description = 'SQL Server named instance. If supplied without --port, SQL Server Browser resolves its port.', order = 14)
    String serverInstance

    @Option(names = ['-s', '--schema'], description = 'Schema name(s) to import', order = 15)
    List<String> schemaNames = []

    @Option(names = ['-r', '--excluded-schemas'], description = 'Schema name(s) to exclude', order = 16)
    List<String> excludeSchemaNames = []

    @Option(names = ['-e', '--excluded-tables'], description = 'Ignore table names like', order = 17)
    List<String> excludeTablesLike

    @Option(names = ['--included-tables'], description = 'Include table names like', order = 18)
    List<String> includeTablesLike

    @Option(names = ['-l', '--enum-lookup-adornment'], description = 'Adornment added to a column to denote it holds enumerable code values that may be looked up in a look up table to retrieve corresponding display names', order = 19)
    List<String> enumLookupAdornment

    @Option(names = ['-g', '--enum-given-adornment'], description = 'Adornment added to a column to denote it holds enumerable code values', order = 20)
    List<String> enumGivenAdornment

    @Option(names = ['-q', '--enum-lookup-table'], description = 'Enumeration display value lookup table details to look up display values for a column value via a lookup table. In the form of a comma list: <display>,<value>,<schema|table|view>. e.g. display,code_value,reference.code_value', order = 21)
    String enumLookupTable

    @Option(names = ['-i', '--enum-ignore-column'], description = 'Exact match of column names to ignore when detecting enumerations', order = 22)
    List<String> enumIgnoreColumn

    @Option(names = ['-j', '--enum-ignore-column-like'], description = 'Match using LIKE of column names to ignore when detecting enumerations', order = 23)
    List<String> enumIgnoreColumnLike

    @Option(names = ['--yaml-config'], description = 'Vendor-targeted YAML import policy file', order = 24)
    String yamlConfigPath

    static void main(final String[] args) throws Throwable {
        SQLCommandLine.execute(SQLServerCommand, args)
    }

    @Override
    protected List<DataModel> importDataModels(ApplicationContext applicationContext, SQLRunSummary runSummary) {
        final SQLServerImportParams serverImportParams = new SQLServerImportParams(
            databaseHost: databaseHost,
            databasePort: databasePort,
            authenticationScheme: authenticationScheme,
            integratedSecurity: integratedSecurity,
            databaseSSL: databaseSSL,
            domain: domain,
            serverInstance: serverInstance,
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
        SQLServerDatabaseDomainDataModelImporter importer = applicationContext.getBean(SQLServerDatabaseDomainDataModelImporter)
        importer.importDomain(serverImportParams)
    }

    @Override
    protected String getDatabaseProductLabel() { 'SQL Server' }

    @Override
    protected int getDefaultDatabasePort() { 1433 }
}
