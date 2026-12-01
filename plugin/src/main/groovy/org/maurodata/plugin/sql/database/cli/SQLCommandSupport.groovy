package org.maurodata.plugin.sql.database.cli

import groovy.util.logging.Slf4j
import io.micronaut.context.ApplicationContext
import org.maurodata.domain.datamodel.DataClass
import org.maurodata.domain.datamodel.DataModel
import org.maurodata.plugin.exporter.json.JsonDataModelExporterPlugin
import picocli.CommandLine.Option

import java.nio.file.Files
import java.nio.file.Path

/** Shared CLI lifecycle and output behavior for each SQL dialect command. */
@Slf4j
abstract class SQLCommandSupport implements Runnable {
    @Option(names = ['-o', '--output'], description = 'Output JSON file.', required = true, order = 4)
    Path output

    @Option(names = ['--log-file'], description = 'Append run logs to this file.', order = 90)
    Path logFile

    @Option(names = ['--quiet'], description = 'Suppress console log messages; file logging is unaffected.', order = 91)
    boolean quiet

    @Option(names = ['--summary'], description = 'Print a run summary, including when --quiet is set.', order = 92)
    boolean summary

    protected abstract List<DataModel> importDataModels(ApplicationContext applicationContext, SQLRunSummary runSummary)

    protected abstract String getSourceDescription()

    protected ApplicationContext startApplicationContext() { ApplicationContext.run() }

    protected byte[] exportModel(DataModel model, ApplicationContext applicationContext) {
        applicationContext.getBean(JsonDataModelExporterPlugin).exportModel(model)
    }

    @Override
    void run() {
        SQLRunSummary runSummary = new SQLRunSummary(source: sourceDescription, outputPath: output?.toString())
        ApplicationContext applicationContext = null
        try {
            SQLRunLogging.configure(logFile, quiet)
            applicationContext = startApplicationContext()
            log.info "Connecting to ${runSummary.source}..."
            log.info 'Importing database metadata...'
            List<DataModel> dataModels = importDataModels(applicationContext, runSummary)
            runSummary.modelsCatalogued = dataModels?.size() ?: 0
            dataModels?.each { DataModel dataModel -> countModel(dataModel, runSummary) }

            if (runSummary.tablesCatalogued == 0 || !dataModels) {
                log.info 'No catalogueable tables were found; no catalogue was written.'
            } else {
                byte[] json = exportModel(dataModels.first(), applicationContext)
                if (output) {
                    Path absoluteOutput = output.toAbsolutePath().normalize()
                    if (Files.isDirectory(absoluteOutput)) throw new IOException("Output path is a directory: ${absoluteOutput}")
                    if (absoluteOutput.parent != null) Files.createDirectories(absoluteOutput.parent)
                    Files.write(absoluteOutput, json)
                    runSummary.catalogueWritten = true
                    log.info "Wrote catalogue to ${absoluteOutput}"
                } else {
                    log.debug(new String(json, 'UTF-8'))
                }
            }
        } catch (Exception exception) {
            runSummary.error = exception.message ?: exception.class.simpleName
            log.error("Database catalogue run failed: ${runSummary.error}", exception)
            if (summary) printRunSummary(runSummary)
            throw exception
        } finally {
            applicationContext?.close()
        }
        if (summary) printRunSummary(runSummary)
    }

    protected static void countModel(DataModel model, SQLRunSummary summary) {
        List<DataClass> pending = new ArrayList<>(model.dataClasses ?: [])
        while (!pending.isEmpty()) {
            DataClass dataClass = pending.remove(pending.size() - 1)
            summary.classesCatalogued++
            summary.columnsCatalogued += dataClass.dataElements?.size() ?: 0
            if (dataClass.dataElements) summary.tablesCatalogued++
            pending.addAll(dataClass.dataClasses ?: [])
        }
    }

    private static void printRunSummary(SQLRunSummary summary) {
        println 'SQL database cataloguer run summary:'
        println "  Status: ${summary.status()}"
        println "  Source: ${summary.source}"
        println "  Output: ${summary.catalogueWritten ? (summary.outputPath ?: '(standard output)') : "${summary.outputPath ?: '(not specified)'} (not written)"}"
        println "  DataModels catalogued: ${summary.modelsCatalogued}"
        println "  Tables catalogued: ${summary.tablesCatalogued}"
        println "  DataClasses catalogued: ${summary.classesCatalogued}"
        println "  Columns catalogued: ${summary.columnsCatalogued}"
        if (summary.lookupTableConfigured() || summary.lookupAttempted()) {
            println "  Lookup table configured: ${summary.lookupTableConfigured() ? 'yes' : 'no'}"
            println "  Lookup attempted: ${summary.lookupAttempted() ? 'yes' : 'no'}"
            println "  Lookup used: ${summary.lookupUsed() ? 'yes' : 'no'}"
            println "  Distinct codes checked: ${summary.codesChecked()}"
            println "  Codes matched: ${summary.codesMatched()}"
            println "  Codes not found: ${summary.codesUnmatched()}"
            println "  Lookup operation failures: ${summary.lookupFailures()}"
            summary.enumerationLookupDetails.each { Map entry ->
                println "    ${entry.identifier}: table=${entry.table}, enabled=${entry.enabled}, attempted=${entry.attempted}, used=${entry.used}, codes=${entry.codesChecked}, matched=${entry.codesMatched}, unmatched=${entry.codesUnmatched}"
            }
        }
        summary.warnings.each { println "  Warning: ${it}" }
        if (summary.error) println "  Error: ${summary.error}"
    }
}
