package org.maurodata.plugin.sql.database.cli

import groovy.util.logging.Slf4j
import io.micronaut.context.ApplicationContext
import org.maurodata.domain.datamodel.DataClass
import org.maurodata.domain.datamodel.DataElement
import org.maurodata.domain.datamodel.DataModel
import org.maurodata.domain.facet.Metadata
import org.maurodata.domain.folder.Folder
import org.maurodata.plugin.exporter.json.JsonDataModelExporterPlugin
import org.maurodata.plugin.exporter.json.JsonFolderExporterPlugin
import picocli.CommandLine.Option

import java.nio.file.Files
import java.nio.file.Path
import java.util.Locale

/** Shared CLI lifecycle and output behavior for the catalogue command. */
@Slf4j
abstract class SQLCommandSupport implements Runnable {
    @Option(names = ['-o', '--output'], description = 'Output JSON file.', required = true, order = 5)
    Path output

    @Option(names = ['--output-model-structure'], description = 'Output structure: DATA_MODEL (default) or VERSIONED_FOLDER (all DataModels in one folder).', defaultValue = 'DATA_MODEL', order = 6)
    String outputModelStructure = 'DATA_MODEL'

    @Option(names = ['--keep-min-max-values'], description = 'Retain exact min_value and max_value metadata in the output; omitted by default.', order = 26)
    boolean keepMinMaxValues

    @Option(names = ['--temp'], description = 'Directory for temporary and transitional files; created if needed.', order = 27)
    Path tempDirectory

    @Option(names = ['--no-generate-summary-metadata'],
        description = 'Skip summary histograms; entropy, imbalance, and suggestionIndex are still generated.', order = 28)
    boolean noGenerateSummaryMetadata

    @Option(names = ['--log-file'], description = 'Append run logs to this file.', order = 90)
    Path logFile

    @Option(names = ['--quiet'], description = 'Suppress console log messages; file logging is unaffected.', order = 91)
    boolean quiet

    @Option(names = ['--summary'], description = 'Print a run summary, including when --quiet is set.', order = 92)
    boolean summary

    protected abstract List<DataModel> importDataModels(ApplicationContext applicationContext, SQLRunSummary runSummary)

    protected abstract String getSourceDescription()

    protected void validateBeforeStarting() {}

    protected ApplicationContext startApplicationContext() { ApplicationContext.run() }

    protected byte[] exportModel(DataModel model, ApplicationContext applicationContext) {
        applicationContext.getBean(JsonDataModelExporterPlugin).exportModel(model)
    }

    protected byte[] exportFolder(Folder folder, ApplicationContext applicationContext) {
        applicationContext.getBean(JsonFolderExporterPlugin).exportModel(folder)
    }

    @Override
    void run() {
        SQLRunSummary runSummary = new SQLRunSummary(source: sourceDescription, outputPath: output?.toString())
        ApplicationContext applicationContext = null
        try {
            String structure = outputModelStructure?.trim()?.toUpperCase(Locale.ROOT)
            if (!(structure in ['DATA_MODEL', 'VERSIONED_FOLDER'])) {
                throw new IllegalArgumentException("Unsupported output model structure '${outputModelStructure}'; use DATA_MODEL or VERSIONED_FOLDER")
            }
            validateBeforeStarting()
            SQLRunLogging.configure(logFile, quiet)
            applicationContext = startApplicationContext()
            log.info "Connecting to ${runSummary.source}..."
            log.info 'Importing database metadata...'
            List<DataModel> dataModels = importDataModels(applicationContext, runSummary)
            if (structure == 'DATA_MODEL' && dataModels?.size() > 1) {
                throw new IllegalArgumentException("The import produced ${dataModels.size()} DataModels; use --output-model-structure VERSIONED_FOLDER to write them all")
            }
            runSummary.modelsCatalogued = dataModels?.size() ?: 0
            dataModels?.each { DataModel dataModel -> countModel(dataModel, runSummary) }
            if (!keepMinMaxValues) dataModels?.each { DataModel dataModel -> removeMinMaxValues(dataModel) }

            if (runSummary.tablesCatalogued == 0 || !dataModels) {
                log.info 'No catalogueable tables were found; no catalogue was written.'
            } else {
                byte[] json
                if (structure == 'VERSIONED_FOLDER') {
                    String folderLabel = output?.fileName?.toString()?.replaceFirst(/(?i)\.json$/, '') ?: 'Catalogue'
                    json = exportFolder(new Folder(label: folderLabel, branchName: 'main', dataModels: dataModels), applicationContext)
                } else {
                    json = exportModel(dataModels.first(), applicationContext)
                }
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

    protected static void removeMinMaxValues(DataModel model) {
        List<DataClass> pending = new ArrayList<>(model.dataClasses ?: [])
        while (!pending.isEmpty()) {
            DataClass dataClass = pending.remove(pending.size() - 1)
            dataClass.dataElements?.each { DataElement element ->
                element.metadata?.removeAll { Metadata metadata -> metadata.key in ['min_value', 'max_value'] }
            }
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
