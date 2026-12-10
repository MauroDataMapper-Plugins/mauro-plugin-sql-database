package org.maurodata.plugin.sql.database

import spock.lang.Specification

class SQLQueryLineageModelBuilderSpec extends Specification {

    def 'builds an abstract table component and refinement graph with directional ItemLinks and output domains'() {
        given:
        String sql = '''
            SELECT CASE WHEN patient.birth_date < DATE '2025-01-01' THEN '65+' ELSE 'under 65' END AS age_band,
                   identifiers.deidentified_patient_id AS patient_id
            FROM raw.patient patient
            JOIN linkage.patient_id_map identifiers
              ON identifiers.source_patient_id = patient.source_patient_id
        '''
        Map<String, Object> analysis = SQLQueryLineageAnalyzer.analyze(sql, 'menu.patient_profile')

        when:
        SQLQueryLineageModel model = SQLQueryLineageModelBuilder.build(analysis)
        String abstractDiagram = SQLQueryLineageMermaidRenderer.renderAbstractComponent(model)
        String detailDiagram = SQLQueryLineageMermaidRenderer.renderColumnDetail(model)

        then:
        model.abstractComponent.type == 'DataFlow'
        model.analysisView().sourceRelations.toSet() == ['raw.patient', 'linkage.patient_id_map'] as Set
        model.queryRefinement.refinesComponentPath == model.abstractComponent.path
        model.itemLinks.any { SQLQueryLineageModel.ItemLink link ->
            link.type == 'has refinement' && link.sourcePath == model.abstractComponent.path &&
                link.targetPath == model.queryRefinement.path
        }
        model.itemLinks.any { SQLQueryLineageModel.ItemLink link ->
            link.role == 'input' && link.targetPath == model.abstractComponent.path &&
                link.sourcePath == 'dc:raw/dc:patient'
        }
        model.itemLinks.any { SQLQueryLineageModel.ItemLink link ->
            link.role == 'output' && link.sourcePath == model.abstractComponent.path &&
                link.targetPath == 'dc:menu/dc:patient_profile'
        }
        model.itemLinks.any { SQLQueryLineageModel.ItemLink link ->
            link.role == 'join match' &&
                link.sourcePath == 'dc:raw/dc:patient' && link.targetPath == 'dc:linkage/dc:patient_id_map' &&
                link.metadata['lineage.leftColumn'].endsWith('/de:source_patient_id') &&
                link.metadata['lineage.rightColumn'].endsWith('/de:source_patient_id')
        }
        model.itemLinks.any { SQLQueryLineageModel.ItemLink link ->
            link.role == 'contributes to' &&
                link.sourcePath == 'dc:linkage/dc:patient_id_map' && link.targetPath == 'dc:menu/dc:patient_profile'
        }
        SQLQueryLineageModel.Component derivation = model.components.find { it.label == 'Derive: age_band' }
        derivation
        derivation.role == 'derivation'
        model.analysisView().outputs.find { it.name == 'age_band' }.componentRole == 'derivation'
        derivation.items.any { it.kind == 'literal' && it.value == "DATE '2025-01-01'" }
        !derivation.items.any { it.kind == 'literal' && it.value in ["'65+'", "'under 65'"] }
        model.itemLinks.any { SQLQueryLineageModel.ItemLink link ->
            link.sourcePath == derivation.path + '/dci:age_band' &&
                link.metadata['lineage.valueDomain'] == '["\'65+\'","\'under 65\'"]'
        }
        !model.itemLinks.any { SQLQueryLineageModel.ItemLink link ->
            link.sourcePath == model.abstractComponent.path && link.targetPath.endsWith('/de:age_band')
        }
        model.abstractProjection().inputs.collectEntries { [(it.relation): it.columns as Set] } == [
            'raw.patient': ['source_patient_id', 'birth_date'] as Set,
            'linkage.patient_id_map': ['source_patient_id', 'deidentified_patient_id'] as Set
        ]
        model.abstractProjection().outputs.collectEntries { [(it.column): it.valueDomain] } == [
            age_band: ["'65+'", "'under 65'"], patient_id: []
        ]
        abstractDiagram.contains('linkage.patient_id_map')
        abstractDiagram.contains('source_patient_id')
        abstractDiagram.contains('birth_date')
        abstractDiagram.contains('deidentified_patient_id')
        abstractDiagram.contains('age_band')
        abstractDiagram.contains("value domain: '65+', 'under 65'")
        !abstractDiagram.contains('join match')
        !abstractDiagram.contains('contributes to')
        abstractDiagram.contains('menu.patient_profile')
        !abstractDiagram.contains('query_transform')
        detailDiagram.contains('subgraph query_transform["DataFlow: menu.patient_profile"]')
        detailDiagram.indexOf('source_table_1["raw.patient"]') <
            detailDiagram.indexOf('subgraph query_transform["DataFlow: menu.patient_profile"]')
        detailDiagram.indexOf('subgraph query_transform["DataFlow: menu.patient_profile"]') <
            detailDiagram.indexOf('subgraph source_table_0["linkage.patient_id_map"]')
        detailDiagram.indexOf('subgraph source_table_0["linkage.patient_id_map"]') <
            detailDiagram.indexOf('\n  end', detailDiagram.indexOf('subgraph query_transform["DataFlow: menu.patient_profile"]'))
        detailDiagram == SQLQueryLineageMermaidRenderer.renderColumnDetail(analysis)
    }

    def 'records lookup selections as role-bearing Components scoped to their lookup relation'() {
        given:
        Map<String, Object> analysis = SQLQueryLineageAnalyzer.analyze('''
            SELECT labels.label AS allergy_label
            FROM raw.allergy_event event
            JOIN reference.value_label labels
              ON labels.value = event.allergy_code
             AND labels.purpose = 'allergy'
        ''', 'menu.allergies')

        when:
        SQLQueryLineageModel model = SQLQueryLineageModelBuilder.build(analysis)
        SQLQueryLineageModel.Component selection = model.components.find { it.role == 'selection' }
        String diagram = SQLQueryLineageMermaidRenderer.renderColumnDetail(model)

        then:
        selection
        selection.items.any { it.kind == 'selection' && it.value.contains("purpose = 'allergy'") }
        model.itemLinks.any { SQLQueryLineageModel.ItemLink link ->
            link.sourcePath == selection.path && link.targetPath == 'dc:reference/dc:value_label' &&
                link.role == 'filters'
        }
        model.analysisView().predicates.any { it.role == 'selection' && it.scopedRelations == ['reference.value_label'] }
        model.itemLinks.any { SQLQueryLineageModel.ItemLink link ->
            link.role == 'join match' && link.metadata['lineage.leftColumnName'] == 'allergy_code' &&
                link.metadata['lineage.rightColumnName'] == 'value'
        }
        diagram.indexOf('subgraph source_table_1["reference.value_label"]') <
            diagram.indexOf('lookup_filter_0["Lookup filter: purpose = \'allergy\'"]')
        diagram.indexOf('lookup_filter_0["Lookup filter: purpose = \'allergy\'"]') <
            diagram.indexOf('\n    end', diagram.indexOf('subgraph source_table_1["reference.value_label"]'))
        diagram.contains('source_field_1_0 --> target_field_0')
        !diagram.contains('lookup_filter_0 --> target_field_0')
        !diagram.contains('selects lookup value')
    }

    def 'records row restrictions as Components scoped to their source relation'() {
        given:
        Map<String, Object> analysis = SQLQueryLineageAnalyzer.analyze('''
            SELECT patient.patient_id AS patient_id
            FROM warehouse.patient patient
            WHERE patient.record_status = 'current'
        ''', 'menu.patient')

        when:
        SQLQueryLineageModel model = SQLQueryLineageModelBuilder.build(analysis)
        SQLQueryLineageModel.Component restriction = model.components.find { it.role == 'restriction' }

        then:
        restriction
        model.itemLinks.any { SQLQueryLineageModel.ItemLink link ->
            link.sourcePath == restriction.path && link.targetPath == 'dc:warehouse/dc:patient' &&
                link.role == 'filters'
        }
        model.analysisView().predicates.any { it.role == 'restriction' && it.scopedRelations == ['warehouse.patient'] }
    }

    def 'Component and ItemLink roles are open-valued and empty by default'() {
        expect:
        new SQLQueryLineageModel.Component().role == ''
        new SQLQueryLineageModel.ItemLink().role == ''
        new SQLQueryLineageModel.Component(role: 'any domain purpose').role == 'any domain purpose'
        new SQLQueryLineageModel.ItemLink(role: 'any relationship purpose').role == 'any relationship purpose'
    }
}
