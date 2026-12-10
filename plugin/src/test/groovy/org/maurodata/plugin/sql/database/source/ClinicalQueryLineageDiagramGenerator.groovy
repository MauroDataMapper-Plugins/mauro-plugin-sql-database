package org.maurodata.plugin.sql.database.source

import org.maurodata.plugin.sql.database.SQLDatabaseDomain
import org.maurodata.plugin.sql.database.SQLQueryLineageMermaidRenderer
import org.maurodata.plugin.sql.database.duckdb.DuckDBFileSQLDatabaseDomain

import java.nio.file.Files
import java.nio.file.Path

/** Regenerates the checked-in Mermaid showcase from the synthetic SQL fixtures. */
final class ClinicalQueryLineageDiagramGenerator {
    private static final List<Map<String, String>> DIAGRAMS = [
        [query: 'patient_profile', file: 'patient-profile', title: 'Patient profile',
         summary: 'The output uses the shared de-identification map and derives a coarse age band from raw date of birth without exposing the date in the output.'],
        [query: 'allergies', file: 'allergies', title: 'Allergies',
         summary: 'The raw allergy code selects a purpose-filtered lookup label; the reaction text comes from the redacted record.'],
        [query: 'pathology', file: 'pathology', title: 'Pathology',
         summary: 'The raw test code selects a label and reference range; the result band is derived from the raw value and those limits.'],
        [query: 'surgery', file: 'surgery', title: 'Surgery',
         summary: 'The raw procedure code selects a lookup label and raw urgency is grouped; the report text comes from the redacted record.'],
        [query: 'medicines', file: 'medicines', title: 'Medicines',
         summary: 'The raw medication code selects a lookup label and active status is derived at a fixed snapshot date.'],
        [query: 'clinical_events', file: 'clinical-events', title: 'Clinical event timeline',
         summary: 'Four clinical domains are combined into a common timeline with one consistent de-identified patient identifier.']
    ]

    private ClinicalQueryLineageDiagramGenerator() {}

    static void main(String[] args) {
        Path outputDirectory = args ? Path.of(args[0]) : Path.of('docs/data-flow')
        URL queryResource = ClinicalQueryLineageDiagramGenerator.class.getResource('/query-lineage/queries')
        if (queryResource == null) throw new IllegalStateException('Clinical query fixture resources were not found on the test classpath')
        QueryDirectorySource source = QueryDirectorySource.load(Path.of(queryResource.toURI()), new DuckDBFileSQLDatabaseDomain())
        Map<String, Map<String, String>> schemaColours = SQLQueryLineageMermaidRenderer.schemaColoursForModels(source.lineageModels.values())
        Files.createDirectories(outputDirectory)

        String overview = '''# Query-derived data flow overview

These diagrams are generated from entirely synthetic clinical fixtures; they contain no real patient data. Each arrow in this overview is a plain DataClass-to-DataClass flow: a source table is used by a query that produces a target table. It intentionally leaves out columns, query Components, joins and transformation details. The individual diagrams show each query's projected column boundary and its refinement. The queries use raw fields for unchanged values, redacted tables for scrubbed narrative, a shared patient-ID map and reference data.

```mermaid
''' + SQLQueryLineageMermaidRenderer.renderTableOverviewFromModels(source.lineageModels.values(), schemaColours) + '''```

## Column-level diagrams

'''
        DIAGRAMS.each { Map<String, String> diagram ->
            String analysisKey = SQLDatabaseDomain.virtualRelationKey('menu', diagram.query)
            if (!source.lineageModels.containsKey(analysisKey)) {
                throw new IllegalStateException("Missing fixture query analysis '${diagram.query}'")
            }
            overview += "- [${diagram.title}](${diagram.file}.md)\n"
            String document = """# ${diagram.title}: query data flow

${diagram.summary} These diagrams use synthetic fixture data only. The first is a projected abstract view: it shows every source column used by the query and the output columns, including inferred value domains, while leaving the internal process to the refinement. The second shows column mappings, constants, derivations and row selections or restrictions. A lookup filter and its inputs sit inside the relation it scopes; a derivation that has an explicit supporting-relation link sits inside that relation too. Lookup labels still flow directly to destination fields, and derivation inputs from other relations remain visible across the boundary. A simple one-column mapping gets an unlabelled pass-through point only when its source is outside the component; mappings from relations already inside it connect directly to the target. Exact `CASE` result values appear as the destination column's value domain. Each schema has a consistent colour across the diagrams. Columns are grouped inside their table areas.

## Query source

This is the synthetic SQL used to produce the data flow below. The tool does not include originating query text in catalogue metadata by default; this fixture is shown here to make the relationship between query and diagram concrete.

````sql
${source.sourceCode[analysisKey].trim()}
````

## Projected abstract view

```mermaid
${SQLQueryLineageMermaidRenderer.renderAbstractComponent(source.lineageModels[analysisKey])}```

## Refinement detail

```mermaid
${SQLQueryLineageMermaidRenderer.renderColumnDetail(source.lineageModels[analysisKey], schemaColours)}```
"""
            Files.writeString(outputDirectory.resolve("${diagram.file}.md"), document)
        }
        Files.writeString(outputDirectory.resolve('overview.md'), overview)
        println "Wrote the overview and ${DIAGRAMS.size()} column-level diagrams to ${outputDirectory.toAbsolutePath()}"
    }
}
