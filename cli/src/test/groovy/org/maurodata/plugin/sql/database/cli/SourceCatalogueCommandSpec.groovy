package org.maurodata.plugin.sql.database.cli

import picocli.CommandLine
import spock.lang.Specification

import java.nio.file.Files
import java.nio.file.Path

class SourceCatalogueCommandSpec extends Specification {

    def 'root exposes the shared catalogue and connection preflight commands'() {
        given:
        StringWriter output = new StringWriter()
        CommandLine commandLine = new CommandLine(new SQLDatabaseCommand())
        commandLine.usage(new PrintWriter(output))

        when:
        StringWriter commandHelp = new StringWriter()
        new CommandLine(new SourceCatalogueCommand()).usage(new PrintWriter(commandHelp))

        then:
        output.toString().contains('catalogue')
        output.toString().contains('test-connection')
        !output.toString().contains('sqlserver')
        !output.toString().contains('oracle')
        !output.toString().contains('databricks')
        commandHelp.toString().contains('--connections')
        commandHelp.toString().contains('--source')
        commandHelp.toString().contains('--enum-lookup-source')
        commandHelp.toString().contains('--enum-lookup-rule')
        commandHelp.toString().contains('--yaml-config')
        commandHelp.toString().contains('--[no-]include-views')
        commandHelp.toString().contains('--output-model-structure')
        commandHelp.toString().contains('--keep-min-max-values')
        commandHelp.toString().contains('--temp')
        commandHelp.toString().contains('--no-generate-summary-metadata')
        commandHelp.toString().contains('--log-file')
        commandHelp.toString().contains('--quiet')
        commandHelp.toString().contains('--summary')
    }

    def 'generic command requires named connection file, source, and output before execution'() {
        given:
        StringWriter error = new StringWriter()
        StringWriter output = new StringWriter()
        CommandLine commandLine = new CommandLine(new SQLDatabaseCommand())
        commandLine.setErr(new PrintWriter(error))
        commandLine.setOut(new PrintWriter(output))

        when:
        int exitCode = commandLine.execute('catalogue')

        then:
        exitCode == 2
        error.toString().contains('--connections')
        error.toString().contains('--source')
        error.toString().contains('--output')
        !output.toString().contains('Importing database metadata')
    }

    def 'catalogue parses repeated source references and an optional lookup source'() {
        given:
        SourceCatalogueCommand command = new SourceCatalogueCommand()

        when:
        new CommandLine(command).parseArgs('--connections', 'connections.yaml', '--source', 'caboodle', '--source', 'extracts',
            '--enum-lookup-source', 'reference', '--output', 'catalogue.json', '--include-views',
            '--enum-lookup-rule', 'schema=Clinical;table=Person;column=status_code=>label,code,reference.status')

        then:
        command.connectionsPath == 'connections.yaml'
        command.sourceNames == ['caboodle', 'extracts']
        command.enumLookupSourceName == 'reference'
        command.includeViews
        command.enumLookupRules == ['schema=Clinical;table=Person;column=status_code=>label,code,reference.status']
    }

    def 'summary metadata generation is enabled by default'() {
        expect:
        !new SourceCatalogueCommand().noGenerateSummaryMetadata
    }

    def 'catalogue parses shared temp and summary controls'() {
        given:
        SourceCatalogueCommand command = new SourceCatalogueCommand()

        when:
        new CommandLine(command).parseArgs('--connections', 'connections.yaml', '--source', 'extracts',
            '--output', 'catalogue.json', '--temp', 'work-area', '--no-generate-summary-metadata',
            '--keep-min-max-values')

        then:
        command.tempDirectory.toString() == 'work-area'
        command.noGenerateSummaryMetadata
        command.keepMinMaxValues
    }

    def 'file catalogue uses the requested temp directory and supports both min max output modes'() {
        given:
        Path root = Files.createTempDirectory('generic-file-temp-option')
        Path source = Files.createDirectories(root.resolve('source/clinical'))
        Files.writeString(source.resolve('orders.csv'), 'order_id\n1\n2\n')
        Path connections = root.resolve('connections.yaml')
        Files.writeString(connections, """connections:
  extracts:
    type: file
    settings:
      path: '${root.resolve('source')}'
""")
        Path temp = root.resolve('custom-temp')
        Path output = root.resolve('catalogue.json')

        when:
        int exitCode = new CommandLine(new SourceCatalogueCommand()).execute(
            '--connections', connections.toString(), '--source', 'extracts', '--output', output.toString(),
            '--temp', temp.toString(), '--no-generate-summary-metadata')
        Path retainedOutput = root.resolve('catalogue-with-ranges.json')
        int retainedExitCode = new CommandLine(new SourceCatalogueCommand()).execute(
            '--connections', connections.toString(), '--source', 'extracts', '--output', retainedOutput.toString(),
            '--temp', temp.toString(), '--no-generate-summary-metadata', '--keep-min-max-values')

        then:
        exitCode == 0
        Files.isRegularFile(output)
        Files.isDirectory(temp)
        Files.list(temp).toList().empty
        String json = Files.readString(output)
        !json.contains('min_value')
        !json.contains('max_value')
        json.contains('suggestionIndex')
        !json.contains('summaryMetadataReports')
        retainedExitCode == 0
        Files.readString(retainedOutput).contains('min_value')
        Files.readString(retainedOutput).contains('max_value')
    }

    def 'multiple named file sources are imported into one VersionedFolder'() {
        given:
        Path root = Files.createTempDirectory('catalogue-multiple-sources')
        Path firstSource = Files.createDirectories(root.resolve('first/clinical'))
        Path secondSource = Files.createDirectories(root.resolve('second/reference'))
        Files.writeString(firstSource.resolve('people.csv'), 'person_id\n1\n')
        Files.writeString(secondSource.resolve('codes.csv'), 'code\nA\n')
        Path connections = root.resolve('connections.yaml')
        Files.writeString(connections, """connections:
  people:
    type: file
    settings:
      path: '${root.resolve('first')}'
  codes:
    type: file
    settings:
      path: '${root.resolve('second')}'
""")
        Path output = root.resolve('combined.json')

        when:
        int exitCode = new CommandLine(new SourceCatalogueCommand()).execute(
            '--connections', connections.toString(), '--source', 'people', '--source', 'codes',
            '--output', output.toString(), '--output-model-structure', 'VERSIONED_FOLDER')

        then:
        exitCode == 0
        String json = Files.readString(output)
        json.contains('people')
        json.contains('codes')
        json.contains('People')
        json.contains('Codes')
    }

    def 'catalogue rejects potentially multi model DATA_MODEL output before starting the application'() {
        given:
        PreflightCommand command = new PreflightCommand(sourceNames: ['first', 'second'], output: Path.of('catalogue.json'))

        when:
        command.run()

        then:
        IllegalArgumentException exception = thrown()
        exception.message.contains('VERSIONED_FOLDER')
        !command.applicationContextStarted
    }

    def 'query directory source backed by a file source uses a separate enum lookup source'() {
        given:
        Path root = Files.createTempDirectory('query-source-with-lookup')
        Path data = Files.createDirectories(root.resolve('data'))
        Path lookup = Files.createDirectories(root.resolve('lookup/reference'))
        Path queryDir = Files.createDirectories(root.resolve('queries/clinical'))
        Files.writeString(data.resolve('orders.csv'), 'status\nA\nA\nA\nA\nA\nA\nB\nB\nB\nB\nB\nB\n')
        Files.writeString(lookup.resolve('status.csv'), 'code,label\nA,Active\nB,Blocked\n')
        Files.writeString(queryDir.resolve('orders.sql'), 'select status as status_code from main.orders')
        Path connections = root.resolve('connections.yaml')
        Files.writeString(connections, """connections:
  data:
    type: file
    settings:
      path: '${data}'
  query:
    type: query
    settings:
      path: '${root.resolve('queries')}'
      connection: data
  reference:
    type: file
    settings:
      path: '${root.resolve('lookup')}'
""")
        Path output = root.resolve('catalogue.json')

        when:
        int exitCode = new CommandLine(new SourceCatalogueCommand()).execute(
            '--connections', connections.toString(), '--source', 'query', '--enum-lookup-source', 'reference',
            '--enum-given-adornment', '_code', '--enum-lookup-rule', 'column=status_code=>label,code,reference.status', '--output', output.toString(),
            '--no-generate-summary-metadata')

        then:
        exitCode == 0
        String json = Files.readString(output)
        json.contains('status_code')
        json.contains('Active')
        json.contains('Blocked')
        !json.contains('source_code')

        when:
        int includeSourceCodeExitCode = new CommandLine(new SourceCatalogueCommand()).execute(
            '--connections', connections.toString(), '--source', 'query', '--enum-lookup-source', 'reference',
            '--enum-given-adornment', '_code', '--enum-lookup-rule', 'column=status_code=>label,code,reference.status',
            '--include-query-source-code', '--output', output.toString(), '--no-generate-summary-metadata')

        then:
        includeSourceCodeExitCode == 0
        String withSourceCode = Files.readString(output)
        withSourceCode.contains('source_code')
        withSourceCode.contains('select status as status_code from main.orders')
    }

    def 'test-connection checks file reachability without loading or cataloguing it'() {
        given:
        Path root = Files.createTempDirectory('test-connection-file')
        Path data = Files.createDirectories(root.resolve('data'))
        Files.writeString(data.resolve('orders.csv'), 'id\n1\n')
        Path connections = root.resolve('connections.yaml')
        Files.writeString(connections, """connections:
  extracts:
    type: file
    settings:
      path: '${data}'
""")
        CommandLine command = new CommandLine(new SQLDatabaseCommand())

        when:
        int exitCode = command.execute('test-connection', '--connections', connections.toString(), '--connection', 'extracts')

        then:
        exitCode == 0
    }

    def 'catalogue rejects schema model output before starting the application'() {
        given:
        PreflightCommand command = new PreflightCommand(sourceNames: ['one'], catalogAsDataModel: false,
            output: Path.of('catalogue.json'))

        when:
        command.run()

        then:
        IllegalArgumentException exception = thrown()
        exception.message.contains('VERSIONED_FOLDER')
        !command.applicationContextStarted
    }

    private static class PreflightCommand extends SourceCatalogueCommand {
        boolean applicationContextStarted

        @Override
        protected io.micronaut.context.ApplicationContext startApplicationContext() {
            applicationContextStarted = true
            null
        }
    }
}
