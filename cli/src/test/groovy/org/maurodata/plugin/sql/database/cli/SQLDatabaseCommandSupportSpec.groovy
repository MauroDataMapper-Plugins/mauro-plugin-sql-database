package org.maurodata.plugin.sql.database.cli

import org.maurodata.domain.datamodel.DataClass
import org.maurodata.domain.datamodel.DataElement
import org.maurodata.domain.datamodel.DataModel
import org.maurodata.domain.facet.Metadata
import org.maurodata.domain.folder.Folder
import io.micronaut.context.ApplicationContext
import io.micronaut.context.env.Environment
import org.maurodata.plugin.importer.FileImportParameters
import org.maurodata.plugin.importer.FileParameter
import org.maurodata.plugin.importer.json.JsonFolderImporterPlugin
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

    def 'VERSIONED_FOLDER exports all imported DataModels as children of one folder'() {
        given:
        def output = Files.createTempDirectory('sql-cli-folder').resolve('catalogue.json')
        List<DataModel> models = [fixtureModel('first'), fixtureModel('second')]
        models.each { DataModel model ->
            model.dataClasses.first().dataElements.first().metadata = [
                new Metadata(namespace: 'database', key: 'min_value', value: '1'),
                new Metadata(namespace: 'database', key: 'max_value', value: '9')
            ]
        }
        FixtureCommand command = new FixtureCommand(output: output, outputModelStructure: 'VERSIONED_FOLDER', models: models)

        when:
        command.run()

        then:
        Files.readString(output) == 'folder catalogue'
        command.exportedFolder.label == 'catalogue'
        command.exportedFolder.branchName == 'main'
        command.exportedFolder.dataModels*.label == ['first', 'second']
        models.every { it.dataClasses.first().dataElements.first().metadata.empty }
    }

    def 'min and max values are removed recursively by default before export'() {
        given:
        def output = Files.createTempDirectory('sql-cli-min-max-default').resolve('catalogue.json')
        DataModel model = fixtureModel('catalogue')
        DataElement element = model.dataClasses.first().dataElements.first()
        element.metadata = [
            new Metadata(namespace: 'database', key: 'min_value', value: '1'),
            new Metadata(namespace: 'database', key: 'max_value', value: '9'),
            new Metadata(namespace: 'database', key: 'row_count', value: '10')
        ]
        DataElement nestedElement = new DataElement(label: 'nested column', metadata: [
            new Metadata(namespace: 'database', key: 'min_value', value: '2'),
            new Metadata(namespace: 'database', key: 'max_value', value: '8')
        ])
        model.dataClasses.first().dataClasses = [new DataClass(label: 'nested table', dataElements: [nestedElement])]
        FixtureCommand command = new FixtureCommand(output: output, models: [model])

        when:
        command.run()

        then:
        element.metadata*.key == ['row_count']
        nestedElement.metadata.empty
    }

    def 'keep min max option retains exact values in output model'() {
        given:
        def output = Files.createTempDirectory('sql-cli-min-max-keep').resolve('catalogue.json')
        DataModel model = fixtureModel('catalogue')
        DataElement element = model.dataClasses.first().dataElements.first()
        element.metadata = [
            new Metadata(namespace: 'database', key: 'min_value', value: '1'),
            new Metadata(namespace: 'database', key: 'max_value', value: '9')
        ]
        FixtureCommand command = new FixtureCommand(output: output, keepMinMaxValues: true, models: [model])

        when:
        command.run()

        then:
        element.metadata*.key == ['min_value', 'max_value']
    }

    def 'VERSIONED_FOLDER contains a singleton child when import returns one DataModel'() {
        given:
        def output = Files.createTempDirectory('sql-cli-single-folder').resolve('catalogue.json')
        FixtureCommand command = new FixtureCommand(output: output, outputModelStructure: 'VERSIONED_FOLDER',
            models: [fixtureModel('only')])

        when:
        command.run()

        then:
        command.exportedFolder.dataModels*.label == ['only']
    }

    def 'VERSIONED_FOLDER does not write an empty folder when import returns no DataModels'() {
        given:
        def output = Files.createTempDirectory('sql-cli-empty-folder').resolve('catalogue.json')
        FixtureCommand command = new FixtureCommand(output: output, outputModelStructure: 'VERSIONED_FOLDER', models: [])

        when:
        command.run()

        then:
        !Files.exists(output)
        command.exportedFolder == null
    }

    def 'VERSIONED_FOLDER CLI output round-trips as a Mauro VersionedFolder bundle'() {
        given:
        def output = Files.createTempDirectory('sql-cli-folder-roundtrip').resolve('catalogue.json')
        List<DataModel> models = [fixtureModel('first'), fixtureModel('second')]
        RealFolderFixtureCommand command = new RealFolderFixtureCommand(
            output: output, outputModelStructure: 'VERSIONED_FOLDER', models: models)

        when:
        command.run()
        ApplicationContext context = ApplicationContext.run(Environment.CLI, Environment.TEST)
        def imported = context.getBean(JsonFolderImporterPlugin).importDomain(new FileImportParameters(
            importFile: new FileParameter('catalogue.json', 'application/json', Files.readAllBytes(output))))

        then:
        imported.size() == 1
        imported.first().domainType == 'VersionedFolder'
        imported.first().dataModels*.label == ['first', 'second']

        cleanup:
        context?.close()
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

    private static DataModel fixtureModel(String name = 'fixture') {
        new DataModel(label: name, dataClasses: [new DataClass(label: 'sample', dataElements: [new DataElement(label: 'id')])])
    }

    private static class FixtureCommand extends SQLCommandSupport {
        List<DataModel> models = []
        RuntimeException failure
        Folder exportedFolder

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

        @Override
        protected byte[] exportFolder(Folder folder, ApplicationContext applicationContext) {
            exportedFolder = folder
            'folder catalogue'.bytes
        }
    }

    private static class RealFolderFixtureCommand extends SQLCommandSupport {
        List<DataModel> models = []

        @Override
        protected List<DataModel> importDataModels(ApplicationContext applicationContext, SQLRunSummary runSummary) {
            models
        }

        @Override
        protected String getSourceDescription() { 'SQL Server test database' }
    }
}
