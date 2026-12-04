package org.maurodata.plugin.sql.database.cli

import groovy.transform.CompileStatic
import org.maurodata.plugin.sql.database.SQLDatabaseDomain
import org.maurodata.plugin.sql.database.source.QueryDirectorySource
import org.maurodata.plugin.sql.database.source.SQLSourceConnectionFactory
import org.maurodata.plugin.sql.database.source.SourceConnectionDefinition
import org.maurodata.plugin.sql.database.source.SourceConnectionsConfig
import picocli.CommandLine.Command
import picocli.CommandLine.Option

import javax.sql.DataSource
import java.io.Closeable
import java.nio.file.Files
import java.nio.file.Path
import java.sql.Connection

/** Validates one named source and checks reachability without running catalogue queries. */
@Command(name = 'test-connection', description = [
    'Check a named source configuration and whether it is reachable without cataloguing it.',
    'For file sources this checks the configured path; for query sources it also validates each SQL file.'
], mixinStandardHelpOptions = true, showAtFileInUsageHelp = true, usageHelpWidth = 180,
    sortOptions = true, sortSynopsis = false)
@CompileStatic
class TestConnectionCommand implements Runnable {
    @Option(names = ['--connections'], description = 'YAML file containing named typed connections.', required = true, order = 1)
    String connectionsPath

    @Option(names = ['--connection'], description = 'Connection name to validate and test.', required = true, order = 2)
    String connectionName

    @Option(names = ['--temp'], description = 'Optional temporary workspace to check for catalogue use.', order = 3)
    Path tempDirectory

    @Override
    void run() {
        SourceConnectionsConfig config = SourceConnectionsConfig.load(connectionsPath)
        SourceConnectionDefinition selected = config.get(connectionName)
        println "Configuration file readable: ${Path.of(connectionsPath).toAbsolutePath().normalize()}"
        println "Connection definition found: ${selected.name} (${selected.type})"

        SourceConnectionDefinition database = selected
        QueryDirectorySource queries = null
        if (selected.type == 'query') {
            SQLSourceConnectionFactory.validateSettings(selected)
            database = config.get(selected.settings.connection?.toString())
            if (database.type == 'query') throw new IllegalArgumentException("Query source '${selected.name}' must reference a database or file connection, not another query source")
            SQLDatabaseDomain dialect = SQLSourceConnectionFactory.createDomain(database)
            queries = QueryDirectorySource.load(selected.settings.path, dialect)
            println "Query files validated: ${queries.queries.size()}"
        }
        checkTemporaryDirectory()

        SQLDatabaseDomain domain = SQLSourceConnectionFactory.createDomain(database)
        if (database.type == 'file') {
            Path source = Path.of(database.settings.path.toString()).toAbsolutePath().normalize()
            if (!Files.exists(source) || !Files.isReadable(source)) throw new IllegalArgumentException("File source path is not readable: ${source}; check the path and filesystem permissions")
            println "File source path reachable: ${source}"
            return
        }

        String catalog = SQLSourceConnectionFactory.catalogName(database)
        Map<String, Object> parameters = SQLSourceConnectionFactory.datasourceParameters(database)
        if (queries != null) domain.virtualRelations = queries.queries
        DataSource dataSource = null
        try {
            dataSource = domain.getDatasource(parameters, catalog)
            Connection connection = domain.getConnection(dataSource, parameters)
            try {
                if (connection == null || connection.isClosed()) throw new IllegalStateException('Driver returned no open connection')
                println "Database reachable: connected to ${catalog}"
                println 'No catalogue or query-file SQL was executed.'
            } finally {
                connection.close()
            }
        } catch (Exception exception) {
            String guidance = database.type == 'sqlserver' ?
                'Check host, port or instance, database, authentication settings, and any required native authentication DLL.' :
                (database.type == 'oracle' ? 'Check host, port, service name, credentials, and network access.' :
                    'Check hostname, port, HTTP path, access token, and network access.')
            throw new IllegalArgumentException("Unable to connect using '${selected.name}': ${exception.message}. ${guidance}", exception)
        } finally {
            if (dataSource instanceof Closeable) ((Closeable) dataSource).close()
            else if (dataSource instanceof AutoCloseable) ((AutoCloseable) dataSource).close()
        }
    }

    private void checkTemporaryDirectory() {
        Path directory = tempDirectory == null ? Path.of(System.getProperty('java.io.tmpdir')) : tempDirectory.toAbsolutePath().normalize()
        try {
            Files.createDirectories(directory)
            if (!Files.isDirectory(directory) || !Files.isWritable(directory)) {
                throw new IllegalArgumentException("Temporary directory is not writable: ${directory}; choose a writable directory with --temp")
            }
            Path marker = Files.createTempFile(directory, 'mauro-connection-check-', '.tmp')
            Files.delete(marker)
            println "Temporary workspace writable: ${directory}"
        } catch (IOException exception) {
            throw new IllegalArgumentException("Temporary directory cannot be used: ${directory}; choose a writable directory with --temp", exception)
        }
    }
}
