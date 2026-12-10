package org.maurodata.plugin.sql.database

import spock.lang.Specification

class SQLQueryLineageMermaidRendererSpec extends Specification {

    def 'renders the table overview as plain source-to-target DataClass flows'() {
        given:
        Map<String, Object> analysis = SQLQueryLineageAnalyzer.analyze('''
            SELECT identifiers.deidentified_patient_id AS patient_id,
                   event.status AS status
            FROM raw.patient_event event
            JOIN linkage.patient_id_map identifiers
              ON identifiers.source_patient_id = event.source_patient_id
        ''', 'menu.patient')

        when:
        String diagram = SQLQueryLineageMermaidRenderer.renderTableOverview([analysis])

        then:
        diagram.contains('raw.patient_event')
        diagram.contains('linkage.patient_id_map')
        diagram.contains('menu.patient')
        diagram.readLines().count { String line -> line.contains(' --> ') } == 2
        diagram.readLines().findAll { String line -> line.contains(' --> ') }.every { String line -> !line.contains('|') }
        !diagram.contains('abstract_component')
        !diagram.contains('join match')
        !diagram.contains('contributes to')
        !diagram.contains('source_patient_id')
    }

    def 'renders directional value, predicate, and constant inputs with stable schema colours'() {
        given:
        Map<String, Object> first = SQLQueryLineageAnalyzer.analyze('''
            SELECT terms.label AS code_label
            FROM operations.line_item item
            JOIN terms.code_value terms
              ON terms.purpose = 'medication'
             AND terms.code = item.code
        ''', 'catalogue.line_item_menu')
        Map<String, Object> second = SQLQueryLineageAnalyzer.analyze('''
            SELECT item.code AS item_code
            FROM operations.line_item item
        ''', 'catalogue.item_codes')
        Map<String, Object> derived = SQLQueryLineageAnalyzer.analyze('''
            SELECT CASE WHEN event.end_date >= DATE '2025-01-01'
                        THEN 'ACTIVE' ELSE 'INACTIVE' END AS status
            FROM operations.medication_order event
        ''', 'catalogue.medication_status')
        Map<String, Map<String, String>> schemaColours = SQLQueryLineageMermaidRenderer.schemaColours([first, second, derived])

        when:
        String firstDiagram = SQLQueryLineageMermaidRenderer.renderColumnDetail(first, schemaColours)
        String secondDiagram = SQLQueryLineageMermaidRenderer.renderColumnDetail(second, schemaColours)
        String derivedDiagram = SQLQueryLineageMermaidRenderer.renderColumnDetail(derived, schemaColours)

        then:
        first.outputs[0].sourceColumns == ['terms.code_value.label']
        first.joinMatches.size() == 1
        firstDiagram.contains('source_field_1_1 --> target_field_0')
        !firstDiagram.contains('pass_through_0')
        !firstDiagram.contains('output_mapping_0')
        secondDiagram.contains('pass_through_0(( ))')
        secondDiagram.contains('source_field_0_0 --> pass_through_0')
        secondDiagram.contains('pass_through_0 --> target_field_0')
        secondDiagram.contains('subgraph query_transform["DataFlow: catalogue.item_codes"]')
        !secondDiagram.contains('output_mapping_0')
        firstDiagram.contains('source_field_0_0 -->|join match| source_field_1_0')
        firstDiagram.contains('source_field_1_2 --> lookup_filter_0')
        firstDiagram.contains("lookup_filter_0_literal_0[\"'medication'\"]")
        firstDiagram.contains('lookup_filter_0_literal_0 --> lookup_filter_0')
        firstDiagram.contains("lookup_filter_0[\"Lookup filter: purpose = 'medication'\"]")
        firstDiagram.contains('source_field_1_1 --> target_field_0')
        firstDiagram.indexOf('subgraph source_table_1["terms.code_value"]') <
            firstDiagram.indexOf("lookup_filter_0[\"Lookup filter: purpose = 'medication'\"]")
        firstDiagram.indexOf("lookup_filter_0[\"Lookup filter: purpose = 'medication'\"]") <
            firstDiagram.indexOf('\n    end', firstDiagram.indexOf('subgraph source_table_1["terms.code_value"]'))
        !firstDiagram.contains('lookup_filter_0 --> target_field_0')
        !firstDiagram.contains('selects lookup value')
        !firstDiagram.contains('Selected query rows')
        !firstDiagram.contains('predicate_')
        firstDiagram.contains("class source_field_1_1 ${schemaColours.terms.className}")
        secondDiagram.contains("class source_field_0_0 ${schemaColours.operations.className}")
        derivedDiagram.contains('subgraph query_transform["DataFlow: catalogue.medication_status"]')
        derivedDiagram.contains('constant_0["DATE \'2025-01-01\'"]')
        derivedDiagram.contains('source_field_0_0 --> output_mapping_0')
        derivedDiagram.contains('output_mapping_0 --> target_field_0')
        derivedDiagram.contains("value domain: 'ACTIVE', 'INACTIVE'")
        !derivedDiagram.contains('Selected query rows')
        !derivedDiagram.contains('predicate_')
        schemaColours.operations.className != schemaColours.terms.className
        schemaColours.catalogue.className != schemaColours.operations.className
    }
}
