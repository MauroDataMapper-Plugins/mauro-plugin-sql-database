package org.maurodata.plugin.sql.database.cli

import org.maurodata.domain.datamodel.DataClass
import org.maurodata.domain.datamodel.DataElement
import org.maurodata.domain.datamodel.DataModel
import io.micronaut.context.ApplicationContext
import spock.lang.Specification

import java.nio.file.Files

class SQLDatabaseCommandSupportSpec extends Specification {

    def 'quiet keeps run logs in the append file and summary on the console'() {
        given:
        def root = Files.createTempDirectory('sql-cli-logging')
        def output = root.resolve('catalogue.json')
        def logFile = root.resolve('run.log')
        Files.writeString(logFile, 'existing log entry\n')
        ByteArrayOutputStream console = new ByteArrayOutputStream()
        PrintStream originalOut = System.out
        FixtureCommand command = new FixtureCommand(
            output: output, logFile: logFile, quiet: true, summary: true, models: [fixtureModel()])

        when:
        System.setOut(new PrintStream(console))
        command.run()

        then:
        Files.exists(output)
        Files.readString(output) == 'fixture catalogue'
        Files.readString(logFile).contains('existing log entry')
        Files.readString(logFile).contains('Importing database metadata')
        Files.readString(logFile).contains('Connecting to SQL Server test database')
        !console.toString().contains('Importing database metadata')
        console.toString().contains('Status: SUCCESS')
        console.toString().contains('Tables catalogued: 1')
        console.toString().contains('Columns catalogued: 1')

        cleanup:
        System.setOut(originalOut)
        SQLRunLogging.configure(null, false)
    }

    def 'empty import prints a no-output summary'() {
        given:
        def output = Files.createTempDirectory('sql-cli-empty').resolve('catalogue.json')
        ByteArrayOutputStream console = new ByteArrayOutputStream()
        PrintStream originalOut = System.out
        FixtureCommand command = new FixtureCommand(output: output, quiet: true, summary: true, models: [])

        when:
        System.setOut(new PrintStream(console))
        command.run()

        then:
        !Files.exists(output)
        console.toString().contains('Status: EMPTY (no catalogue written)')
        console.toString().contains('Output:')

        cleanup:
        System.setOut(originalOut)
        SQLRunLogging.configure(null, false)
    }

    def 'failed import prints a failure summary and does not write output'() {
        given:
        def output = Files.createTempDirectory('sql-cli-failed').resolve('catalogue.json')
        ByteArrayOutputStream console = new ByteArrayOutputStream()
        PrintStream originalOut = System.out
        FixtureCommand command = new FixtureCommand(output: output, quiet: true, summary: true,
            failure: new IllegalStateException('connection refused'))

        when:
        System.setOut(new PrintStream(console))
        command.run()

        then:
        IllegalStateException exception = thrown()
        exception.message == 'connection refused'
        !Files.exists(output)
        console.toString().contains('Status: FAILED')
        console.toString().contains('Error: connection refused')

        cleanup:
        System.setOut(originalOut)
        SQLRunLogging.configure(null, false)
    }

    def 'summary reports lookup mappings and their resolution counts'() {
        given:
        SQLRunSummary summary = new SQLRunSummary()
        summary.catalogueWritten = true

        when:
        summary.registerEnumerationLookup('Clinical.orders.status', 'reference.status', true)
        summary.attemptEnumerationLookup('Clinical.orders.status')
        summary.recordEnumerationLookup('Clinical.orders.status', 9, 6)

        then:
        summary.lookupTableConfigured()
        summary.lookupAttempted()
        summary.lookupUsed()
        summary.codesChecked() == 9
        summary.codesMatched() == 6
        summary.codesUnmatched() == 3
        summary.lookupFailures() == 0
        summary.enumerationLookupDetails.first().table == 'reference.status'
        summary.warnings.any { it.contains('did not resolve 3 distinct source code(s)') }
        summary.status() == 'COMPLETED WITH WARNINGS'
    }

    private static DataModel fixtureModel() {
        new DataModel(label: 'fixture', dataClasses: [new DataClass(label: 'sample', dataElements: [new DataElement(label: 'id')])])
    }

    private static class FixtureCommand extends SQLCommandSupport {
        List<DataModel> models = []
        RuntimeException failure

        @Override
        protected List<DataModel> importDataModels(ApplicationContext applicationContext, SQLRunSummary runSummary) {
            if (failure) throw failure
            models
        }

        @Override
        protected String getSourceDescription() { 'SQL Server test database' }

        @Override
        protected ApplicationContext startApplicationContext() { null }

        @Override
        protected byte[] exportModel(DataModel model, ApplicationContext applicationContext) {
            'fixture catalogue'.bytes
        }
    }
}
