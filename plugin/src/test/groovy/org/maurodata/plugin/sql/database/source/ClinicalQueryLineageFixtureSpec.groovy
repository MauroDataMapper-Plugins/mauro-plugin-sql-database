package org.maurodata.plugin.sql.database.source

import org.maurodata.plugin.sql.database.SQLDatabaseDomain
import org.maurodata.plugin.sql.database.SQLQueryLineageModel
import org.maurodata.plugin.sql.database.duckdb.DuckDBFileSQLDatabaseDomain
import spock.lang.Specification

import java.nio.file.Files
import java.nio.file.Path
import java.sql.Connection
import java.sql.PreparedStatement
import java.sql.ResultSet
import java.sql.ResultSetMetaData
import javax.sql.DataSource

class ClinicalQueryLineageFixtureSpec extends Specification {

    def 'analyses and runs synthetic clinical menu queries across raw, redacted, linkage and reference schemas'() {
        given: 'synthetic file schemas and menu query fixtures'
        Path sourcePath = Path.of(getClass().getResource('/query-lineage/source').toURI())
        Path queryPath = Path.of(getClass().getResource('/query-lineage/queries').toURI())
        Path tempPath = Files.createTempDirectory('clinical-query-lineage')
        DuckDBFileSQLDatabaseDomain dialect = new DuckDBFileSQLDatabaseDomain()
        QueryDirectorySource source = QueryDirectorySource.load(queryPath, dialect)
        Map<String, Object> connectionParameters = [sourcePath: sourcePath.toString(),
            tempDirectory: tempPath.toString(), delimitedFirstRowIsHeader: true, delimitedDetectTypes: true]
        DataSource dataSource = dialect.getDatasource(connectionParameters, 'clinical-fixture')
        Connection connection = dialect.getConnection(dataSource, connectionParameters)

        when: 'the shared query source discovers output fields and the test executes each query'
        List<Map<String, Object>> tables = source.tableRows('clinical-fixture', [], [])
        List<Map<String, Object>> discoveredColumns = source.columnRows(connection, dialect, 'clinical-fixture', tables)
        Map<String, List<Map<String, Object>>> rowsByQuery = [:]
        source.queries.each { String key, String sql ->
            String queryName = key.substring(key.indexOf('\u0000') + 1)
            rowsByQuery[queryName] = executeRows(connection, sql)
        }

        then: 'all six target relations are represented and have discoverable output columns'
        source.queries.keySet() == [
            SQLDatabaseDomain.virtualRelationKey('menu', 'patient_profile'),
            SQLDatabaseDomain.virtualRelationKey('menu', 'allergies'),
            SQLDatabaseDomain.virtualRelationKey('menu', 'pathology'),
            SQLDatabaseDomain.virtualRelationKey('menu', 'surgery'),
            SQLDatabaseDomain.virtualRelationKey('menu', 'medicines'),
            SQLDatabaseDomain.virtualRelationKey('menu', 'clinical_events')
        ] as Set
        discoveredColumns*.table_name.toSet() == ['patient_profile', 'allergies', 'pathology', 'surgery', 'medicines', 'clinical_events'] as Set

        and: 'the patient profile uses raw demographics, a generalised birth year and the shared identifier map'
        lineage(source, 'patient_profile').sourceRelations.toSet() == [
            'raw.patient', 'linkage.patient_id_map'
        ] as Set
        output(source, 'patient_profile', 'patient_id').sourceColumns == ['linkage.patient_id_map.deidentified_patient_id']
        output(source, 'patient_profile', 'age_band').sourceColumns == ['raw.patient.date_of_birth']
        output(source, 'patient_profile', 'age_band').constants == ['2025', '18', '40', '65']
        joinPairs(lineage(source, 'patient_profile')) == [
            'linkage.patient_id_map.source_patient_id=raw.patient.source_patient_id'
        ] as Set
        output(source, 'patient_profile', 'sex').sourceColumns == ['raw.patient.sex']
        output(source, 'patient_profile', 'region_code').sourceColumns == ['raw.patient.region_code']
        rowsByQuery.patient_profile*.age_band == ['40-64', '65+', '0-17']
        rowsByQuery.patient_profile*.patient_id.toSet() == ['DEID-A71C', 'DEID-B82D', 'DEID-C93E'] as Set

        and: 'the allergy lookup traces its label and matching code, while narrative comes from the redacted table'
        output(source, 'allergies', 'allergy_label').sourceColumns == ['reference.value_label.label']
        output(source, 'allergies', 'reaction_summary').sourceColumns == ['redacted.allergy_event.reaction_text_redacted']
        joinPairs(lineage(source, 'allergies')).containsAll([
            'raw.allergy_event.allergy_code=reference.value_label.value',
            'raw.allergy_event.allergy_event_id=redacted.allergy_event.allergy_event_id'
        ])
        output(source, 'allergies', 'onset_date').sourceColumns == ['raw.allergy_event.onset_date']
        rowsByQuery.allergies*.reaction_summary.every { it.toString().contains('name removed') }
        rowsByQuery.allergies.find { it.patient_id == 'DEID-C93E' }.allergy_label == null

        and: 'pathology traces lookup codes and range keys back to their raw source'
        output(source, 'pathology', 'test_label').sourceColumns == ['reference.value_label.label']
        output(source, 'pathology', 'result_band').sourceColumns.toSet() == [
            'raw.pathology_result.numeric_value', 'reference.pathology_range.low_limit',
            'reference.pathology_range.high_limit'
        ] as Set
        joinPairs(lineage(source, 'pathology')).containsAll([
            'raw.pathology_result.test_code=reference.value_label.value',
            'raw.pathology_result.test_code=reference.pathology_range.test_code'
        ])
        rowsByQuery.pathology*.result_band == ['LOW', 'IN_RANGE', 'HIGH']

        and: 'surgery and medication outputs use raw unchanged fields plus redacted narrative'
        output(source, 'surgery', 'procedure_label').sourceColumns == ['reference.value_label.label']
        output(source, 'surgery', 'urgency_group').sourceColumns == ['raw.surgery_report.urgency']
        rowsByQuery.surgery*.urgency_group == ['PLANNED', 'URGENT']
        output(source, 'medicines', 'medication_label').sourceColumns == ['reference.value_label.label']
        output(source, 'medicines', 'status_at_snapshot').sourceColumns.toSet() == [
            'raw.medication_order.start_date', 'raw.medication_order.end_date'
        ] as Set
        output(source, 'medicines', 'status_at_snapshot').constants == ["DATE '2025-01-01'"]
        output(source, 'medicines', 'status_at_snapshot').valueDomain.toSet() == ["'ACTIVE'", "'INACTIVE'"] as Set
        lineage(source, 'medicines').predicates.any { Map<String, Object> predicate ->
            predicate.scope == 'JOIN' && predicate.columns.contains('reference.value_label.purpose') &&
                predicate.constants == ["'medication'"]
        }
        rowsByQuery.medicines*.status_at_snapshot == ['ACTIVE', 'INACTIVE']

        and: 'the combined timeline merges four domains without projecting raw identifiers or narratives'
        rowsByQuery.clinical_events.size() == 10
        lineage(source, 'clinical_events').sourceRelations.toSet() == [
            'raw.allergy_event', 'raw.pathology_result', 'raw.surgery_report', 'raw.medication_order',
            'redacted.allergy_event', 'redacted.pathology_result', 'redacted.surgery_report',
            'redacted.medication_order', 'linkage.patient_id_map', 'reference.value_label'
        ] as Set
        output(source, 'clinical_events', 'event_type').valueDomain.toSet() == [
            "'ALLERGY'", "'PATHOLOGY'", "'SURGERY'", "'MEDICATION'"
        ] as Set
        source.lineageAnalyses.values().every { Map<String, Object> analysis ->
            analysis.warnings.isEmpty()
        }
        source.lineageAnalyses.values().every { Map<String, Object> analysis ->
            ((List<Map<String, Object>>) analysis.outputs).every { Map<String, Object> item ->
                !((List<String>) item.sourceColumns).any { String column ->
                    column.endsWith('.full_name') || column.endsWith('.synthetic_nhs_number') ||
                        column.endsWith('.postcode') || column.endsWith('.raw_reaction_text') ||
                        column.endsWith('.raw_report_text') || column.endsWith('.raw_instructions')
                }
            }
        }

        and: 'the Mermaid views keep table-level and column-level relationships distinct'
        String overview = org.maurodata.plugin.sql.database.SQLQueryLineageMermaidRenderer
            .renderTableOverviewFromModels(source.lineageModels.values())
        String patientAbstract = org.maurodata.plugin.sql.database.SQLQueryLineageMermaidRenderer
            .renderAbstractComponent(source.lineageModels[SQLDatabaseDomain.virtualRelationKey('menu', 'patient_profile')])
        String patientColumns = org.maurodata.plugin.sql.database.SQLQueryLineageMermaidRenderer
            .renderColumnDetail(source.lineageModels[SQLDatabaseDomain.virtualRelationKey('menu', 'patient_profile')])
        String allergyColumns = org.maurodata.plugin.sql.database.SQLQueryLineageMermaidRenderer
            .renderColumnDetail(lineage(source, 'allergies'))
        SQLQueryLineageModel pathologyModel = source.lineageModels[SQLDatabaseDomain.virtualRelationKey('menu', 'pathology')]
        String pathologyColumns = org.maurodata.plugin.sql.database.SQLQueryLineageMermaidRenderer
            .renderColumnDetail(pathologyModel)
        String medicineColumns = org.maurodata.plugin.sql.database.SQLQueryLineageMermaidRenderer
            .renderColumnDetail(lineage(source, 'medicines'))
        String eventColumns = org.maurodata.plugin.sql.database.SQLQueryLineageMermaidRenderer
            .renderColumnDetail(lineage(source, 'clinical_events'))
        overview.contains('redacted.allergy_event')
        !overview.contains('redacted.patient_profile')
        overview.contains('menu.allergies')
        overview.contains(' --> ')
        !overview.contains('|')
        !overview.contains('abstract_component')
        !overview.contains('reaction_text_redacted')
        patientAbstract.contains('raw.patient')
        patientAbstract.contains('linkage.patient_id_map')
        patientAbstract.contains('menu.patient_profile')
        patientAbstract.contains('source_patient_id')
        patientAbstract.contains('deidentified_patient_id')
        patientAbstract.contains('date_of_birth')
        patientAbstract.contains('age_band')
        patientAbstract.contains("value domain: '0-17', '18-39', '40-64', '65+'")
        !patientAbstract.contains('join match')
        !patientAbstract.contains('contributes to')
        !patientAbstract.contains('query_transform')
        source.lineageModels[SQLDatabaseDomain.virtualRelationKey('menu', 'patient_profile')]
            .abstractProjection().inputs.collectEntries { [(it.relation): it.columns as Set] } == [
                'raw.patient': ['sex', 'source_patient_id', 'date_of_birth', 'region_code'] as Set,
                'linkage.patient_id_map': ['source_patient_id', 'deidentified_patient_id'] as Set
            ]
        source.lineageModels[SQLDatabaseDomain.virtualRelationKey('menu', 'patient_profile')]
            .abstractProjection().outputs.collectEntries { [(it.column): it.valueDomain] } == [
                patient_id: [], age_band: ["'0-17'", "'18-39'", "'40-64'", "'65+'"],
                sex: [], region_code: []
            ]
        SQLQueryLineageModel allergyModel = source.lineageModels[SQLDatabaseDomain.virtualRelationKey('menu', 'allergies')]
        allergyModel.abstractProjection().inputs.collectEntries { [(it.relation): it.columns as Set] } == [
            'raw.allergy_event': ['status', 'onset_date', 'source_patient_id', 'allergy_event_id', 'allergy_code'] as Set,
            'redacted.allergy_event': ['allergy_event_id', 'reaction_text_redacted'] as Set,
            'linkage.patient_id_map': ['source_patient_id', 'deidentified_patient_id'] as Set,
            'reference.value_label': ['purpose', 'value', 'label'] as Set
        ]
        allergyModel.abstractProjection().outputs.collectEntries { [(it.column): it.valueDomain] } == [
            patient_id: [], allergy_label: [], reaction_summary: [], onset_date: [],
            allergy_status: ["'ACTIVE'", "'INACTIVE'"]
        ]
        String allergyAbstract = org.maurodata.plugin.sql.database.SQLQueryLineageMermaidRenderer
            .renderAbstractComponent(allergyModel)
        allergyAbstract.contains('reaction_text_redacted')
        allergyAbstract.contains('allergy_code')
        allergyAbstract.contains('reference.value_label')
        allergyAbstract.contains("value domain: 'ACTIVE', 'INACTIVE'")
        !allergyAbstract.contains('join match')
        !allergyAbstract.contains('Lookup filter')
        patientColumns.contains('source_field_1_3["source_patient_id"]')
        patientColumns.contains('source_field_0_1["source_patient_id"]')
        patientColumns.contains('source_field_1_3 -->|join match| source_field_0_1')
        patientColumns.contains('source_field_0_0 --> target_field_0')
        !patientColumns.contains('pass_through_0')
        patientColumns.contains('source_field_1_2 --> pass_through_2')
        patientColumns.contains('pass_through_2 --> target_field_2')
        patientColumns.contains('source_field_1_1 --> pass_through_3')
        patientColumns.contains('pass_through_3 --> target_field_3')
        !patientColumns.contains('Selected query rows')
        allergyColumns.contains('subgraph source_table_')
        allergyColumns.contains('reference.value_label')
        allergyColumns.contains('reaction_text_redacted')
        allergyColumns.contains('allergy_label')
        allergyColumns.contains("value domain: 'ACTIVE', 'INACTIVE'")
        allergyColumns.contains('source_field_3_0 --> target_field_1')
        allergyColumns.indexOf('subgraph source_table_3["reference.value_label"]') <
            allergyColumns.indexOf('lookup_filter_0["Lookup filter: purpose = \'allergy\'"]')
        allergyColumns.indexOf('lookup_filter_0["Lookup filter: purpose = \'allergy\'"]') <
            allergyColumns.indexOf('\n    end', allergyColumns.indexOf('subgraph source_table_3["reference.value_label"]'))
        !allergyColumns.contains('lookup_filter_0 --> target_field_1')
        !allergyColumns.contains('selects lookup value')
        allergyColumns.contains('source_field_3_1 --> lookup_filter_0')
        allergyColumns.contains("lookup_filter_0_literal_0 --> lookup_filter_0")
        allergyColumns.contains('-->')
        !allergyColumns.contains('-.->')
        allergyColumns.contains('raw.allergy_event')
        allergyColumns.contains('reference.value_label')
        allergyColumns.contains('classDef schema_colour_')
        !allergyColumns.contains('redactedField')
        allergyColumns.contains('allergy_code')
        allergyColumns.contains('value')
        allergyColumns.contains("Lookup filter: purpose = 'allergy'")
        !allergyColumns.contains('predicate_')
        !allergyColumns.contains('Selected query rows')
        SQLQueryLineageModel.Component resultBand = pathologyModel.components.find { it.label == 'Derive: result_band' }
        resultBand.role == 'derivation'
        pathologyModel.itemLinks.any { SQLQueryLineageModel.ItemLink link ->
            link.sourcePath == 'dc:reference/dc:pathology_range' &&
                link.targetPath == resultBand.path && link.role == 'supports'
        }
        pathologyColumns.indexOf('subgraph source_table_3["reference.pathology_range"]') <
            pathologyColumns.indexOf('output_mapping_4["Derive: result_band"]')
        pathologyColumns.indexOf('output_mapping_4["Derive: result_band"]') <
            pathologyColumns.indexOf('\n    end', pathologyColumns.indexOf('subgraph source_table_3["reference.pathology_range"]'))
        pathologyColumns.contains('source_field_3_0 --> output_mapping_4')
        pathologyColumns.contains('source_field_3_1 --> output_mapping_4')
        pathologyColumns.contains('source_field_1_0 --> output_mapping_4')
        pathologyColumns.contains('output_mapping_4 --> target_field_4')
        medicineColumns.contains("value domain: 'ACTIVE', 'INACTIVE'")
        medicineColumns.contains("constant_0[\"DATE '2025-01-01'\"]")
        !medicineColumns.contains("[\"'ACTIVE'\"]")
        !medicineColumns.contains("[\"'INACTIVE'\"]")
        !medicineColumns.contains('Selected query rows')
        medicineColumns.contains("Lookup filter: purpose = 'medication'")
        eventColumns.readLines().count { String line -> line.contains('Lookup filter: purpose =') } == 4
        ["'allergy'", "'pathology'", "'procedure'", "'medication'"].every { String purpose ->
            eventColumns.contains("Lookup filter: purpose = ${purpose}")
        }
        eventColumns.contains('|join match|')
        eventColumns.contains('source_patient_id')
        eventColumns.contains("value domain: 'ALLERGY', 'PATHOLOGY', 'SURGERY', 'MEDICATION'")
        !eventColumns.contains('Selected query rows')

        cleanup:
        connection?.close()
        (dataSource as AutoCloseable)?.close()
        if (tempPath) deleteTree(tempPath)
    }

    private static Map<String, Object> lineage(QueryDirectorySource source, String queryName) {
        source.lineageAnalyses[SQLDatabaseDomain.virtualRelationKey('menu', queryName)]
    }

    private static Map<String, Object> output(QueryDirectorySource source, String queryName, String outputName) {
        ((List<Map<String, Object>>) lineage(source, queryName).outputs).find { Map<String, Object> item -> item.name == outputName }
    }

    private static Set<String> joinPairs(Map<String, Object> analysis) {
        Set<String> pairs = [] as Set<String>
        ((List<Map<String, Object>>) analysis.joinMatches).each { Map<String, Object> match ->
            List<Map<String, String>> leftColumns = match.leftColumns as List<Map<String, String>>
            List<Map<String, String>> rightColumns = match.rightColumns as List<Map<String, String>>
            leftColumns.each { Map<String, String> left ->
                rightColumns.each { Map<String, String> right ->
                    pairs.add(["${left.relation}.${left.column}", "${right.relation}.${right.column}"].sort().join('='))
                }
            }
        }
        pairs
    }

    private static List<Map<String, Object>> executeRows(Connection connection, String sql) {
        PreparedStatement statement = null
        ResultSet resultSet = null
        try {
            statement = connection.prepareStatement(sql)
            resultSet = statement.executeQuery()
            ResultSetMetaData metadata = resultSet.metaData
            List<Map<String, Object>> rows = []
            while (resultSet.next()) {
                Map<String, Object> row = new LinkedHashMap<>()
                for (int index = 1; index <= metadata.columnCount; index++) {
                    row[metadata.getColumnLabel(index)] = resultSet.getObject(index)
                }
                rows.add(row)
            }
            rows
        } finally {
            resultSet?.close()
            statement?.close()
        }
    }

    private static void deleteTree(Path root) {
        try (java.util.stream.Stream<Path> paths = Files.walk(root)) {
            paths.sorted(Comparator.reverseOrder()).forEach { Path path -> Files.deleteIfExists(path) }
        }
    }
}
