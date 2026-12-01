package org.maurodata.plugin.sql.database.cli

import picocli.CommandLine
import spock.lang.Specification

import java.nio.file.Files
import java.nio.file.Path

class SourceCatalogueCommandSpec extends Specification {

    def 'generic catalogue command exposes named source and shared harness options'() {
        given:
        StringWriter output = new StringWriter()
        CommandLine commandLine = new CommandLine(new SQLDatabaseCommand())
        commandLine.usage(new PrintWriter(output))

        when:
        StringWriter commandHelp = new StringWriter()
        new CommandLine(new SourceCatalogueCommand()).usage(new PrintWriter(commandHelp))

        then:
        output.toString().contains('catalogue')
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

    def 'generic command parses separate source and lookup source references'() {
        given:
        SourceCatalogueCommand command = new SourceCatalogueCommand()

        when:
        new CommandLine(command).parseArgs('--connections', 'connections.yaml', '--source', 'caboodle',
            '--enum-lookup-source', 'reference', '--output', 'catalogue.json', '--include-views',
            '--enum-lookup-rule', 'schema=Clinical;table=Person;column=status_code=>label,code,reference.status')

        then:
        command.connectionsPath == 'connections.yaml'
        command.sourceName == 'caboodle'
        command.enumLookupSourceName == 'reference'
        command.includeViews
        command.enumLookupRules == ['schema=Clinical;table=Person;column=status_code=>label,code,reference.status']
    }

    def 'summary metadata generation is enabled by default'() {
        expect:
        !new SourceCatalogueCommand().noGenerateSummaryMetadata
    }

    def 'generic catalogue command parses shared temp and summary controls'() {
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

    def 'generic CSV command uses the requested temp directory and omits private range metadata by default'() {
        given:
        Path root = Files.createTempDirectory('generic-csv-temp-option')
        Path source = Files.createDirectories(root.resolve('source/clinical'))
        Files.writeString(source.resolve('orders.csv'), 'order_id\n1\n2\n')
        Path connections = root.resolve('connections.yaml')
        Files.writeString(connections, """connections:
  extracts:
    type: duckdb-csv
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
}
