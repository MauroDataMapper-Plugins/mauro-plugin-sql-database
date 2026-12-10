package org.maurodata.plugin.sql.database

import spock.lang.Specification

class SQLQueryLineageAnalyzerSpec extends Specification {

    def 'maps direct references and columns nested in functions to aliased outputs'() {
        when:
        Map<String, Object> result = SQLQueryLineageAnalyzer.analyze('''
            SELECT UPPER(p.given_name) AS display_name,
                   COALESCE(p.family_name, p.preferred_name) AS family_name,
                   p.age + 1 AS next_age
            FROM people p
        ''', 'main.people_view')

        then:
        result.outputs.collect { it.name } == ['display_name', 'family_name', 'next_age']
        result.outputs*.sourceColumns == [['people.given_name'],
                                          ['people.family_name', 'people.preferred_name'],
                                          ['people.age']]
        result.tableDependencies == [[source: 'people', target: 'main.people_view']]
        result.warnings.isEmpty()
    }

    def 'keeps lookup key matches separate from values mapped to output columns'() {
        when:
        Map<String, Object> result = SQLQueryLineageAnalyzer.analyze('''
            SELECT labels.label AS code_label
            FROM records r
            LEFT JOIN reference.value_label labels
              ON labels.purpose = 'allergy'
             AND labels.value = r.allergy_code
        ''')

        then:
        result.outputs[0].valueSourceColumns == ['reference.value_label.label']
        result.outputs[0].sourceColumns == ['reference.value_label.label']
        result.joinMatches.size() == 1
        result.joinMatches[0].leftColumns == [[relation: 'records', column: 'allergy_code']]
        result.joinMatches[0].rightColumns == [[relation: 'reference.value_label', column: 'value']]
        result.joinMatches[0].directional
        result.predicates*.scope == ['JOIN', 'JOIN']
        result.predicates[0].columns == ['reference.value_label.purpose']
        result.predicates[0].constants == ["'allergy'"]
        result.predicates[1].columns.toSet() == ['reference.value_label.value', 'records.allergy_code'] as Set
        result.predicates[1].constants.isEmpty()
    }

    def 'captures fixed output values and row filters as directional lineage inputs'() {
        when:
        Map<String, Object> result = SQLQueryLineageAnalyzer.analyze('''
            SELECT CASE WHEN event.end_date IS NULL OR event.end_date >= DATE '2025-01-01'
                        THEN 'ACTIVE' ELSE 'INACTIVE' END AS status_at_snapshot
            FROM medication_event event
            WHERE event.medication_code IS NOT NULL
        ''', 'menu.medications')

        then:
        result.outputs[0].sourceColumns == ['medication_event.end_date']
        result.outputs[0].constants == ["DATE '2025-01-01'"]
        result.outputs[0].valueDomain.toSet() == ["'ACTIVE'", "'INACTIVE'"] as Set
        result.predicates.size() == 1
        result.predicates[0].scope == 'WHERE'
        result.predicates[0].columns == ['medication_event.medication_code']
        result.predicates[0].constants.isEmpty()
    }

    def 'follows output constants through a CTE projection'() {
        when:
        Map<String, Object> result = SQLQueryLineageAnalyzer.analyze('''
            WITH labelled AS (
                SELECT CASE WHEN p.active = 1 THEN 'ACTIVE' ELSE 'INACTIVE' END AS status
                FROM people p
            )
            SELECT l.status AS menu_status FROM labelled l
        ''')

        then:
        result.outputs[0].sourceColumns == ['people.active']
        result.outputs[0].constants == ['1']
        result.outputs[0].valueDomain.toSet() == ["'ACTIVE'", "'INACTIVE'"] as Set
    }

    def 'records join matches between aliases of the same source relation'() {
        when:
        Map<String, Object> result = SQLQueryLineageAnalyzer.analyze('''
            SELECT manager.name AS manager_name
            FROM staff employee
            JOIN staff manager ON employee.manager_id = manager.staff_id
        ''')

        then:
        result.outputs[0].sourceColumns == ['staff.name']
        result.joinMatches == [[
            leftColumns: [[relation: 'staff', column: 'manager_id']],
            rightColumns: [[relation: 'staff', column: 'staff_id']],
            directional: false,
            predicate: 'employee.manager_id = manager.staff_id'
        ]]
    }

    def 'uses one qualified use in the same select scope to resolve an unqualified reference'() {
        when:
        Map<String, Object> result = SQLQueryLineageAnalyzer.analyze('''
            SELECT id AS person_id, p.id AS qualified_person_id
            FROM people p JOIN visits v ON p.person_id = v.person_id
        ''')

        then:
        result.outputs[0].sourceColumns == ['people.id']
        result.outputs[0].unresolvedColumns.isEmpty()
        result.outputs[1].sourceColumns == ['people.id']
        result.warnings.isEmpty()
    }

    def 'uses same-scope qualified evidence to resolve an unqualified predicate input'() {
        when:
        Map<String, Object> result = SQLQueryLineageAnalyzer.analyze('''
            SELECT p.id AS person_id
            FROM people p JOIN visits v ON p.person_id = v.person_id
            WHERE id = 7
        ''')

        then:
        result.predicates.find { it.scope == 'WHERE' }.columns == ['people.id']
        result.predicates.find { it.scope == 'WHERE' }.constants == ['7']
    }

    def 'leaves a multi-relation unqualified reference unresolved and reports a warning'() {
        when:
        Map<String, Object> result = SQLQueryLineageAnalyzer.analyze('''
            SELECT id AS person_id
            FROM people p JOIN visits v ON p.person_id = v.person_id
        ''')

        then:
        result.outputs[0].sourceColumns.isEmpty()
        result.outputs[0].unresolvedColumns == [[column: 'id', reason: 'no unique source relation can be inferred without database metadata']]
        result.warnings.any { it.contains("Output 'person_id'") && it.contains('id') }
    }

    def 'does not use qualified references from a nested select scope as evidence'() {
        when:
        Map<String, Object> result = SQLQueryLineageAnalyzer.analyze('''
            SELECT id AS person_id,
                   EXISTS (SELECT p.id FROM archive_people p) AS archived
            FROM people p JOIN visits v ON p.person_id = v.person_id
        ''')

        then:
        result.outputs[0].sourceColumns.isEmpty()
        result.outputs[0].unresolvedColumns*.column == ['id']
        result.outputs[1].sourceColumns.isEmpty()
        result.warnings.any { it.contains("Output 'person_id'") }
    }

    def 'records table-level dependencies for relations that shape the rows'() {
        when:
        Map<String, Object> result = SQLQueryLineageAnalyzer.analyze('''
            SELECT p.id AS person_id
            FROM people p JOIN visits v ON p.id = v.person_id
            WHERE v.status = 'active'
        ''', 'clinical.active_people')

        then:
        result.tableDependencies == [
            [source: 'people', target: 'clinical.active_people'],
            [source: 'visits', target: 'clinical.active_people']
        ]
    }

    def 'reports wildcard expansion as a warning in static analysis'() {
        when:
        Map<String, Object> result = SQLQueryLineageAnalyzer.analyze('SELECT p.* FROM people p')

        then:
        result.outputs.size() == 1
        result.outputs[0].wildcard
        result.outputs[0].sourceColumns.isEmpty()
        result.warnings.any { it.contains('requires database metadata') }
    }

    def 'merges output dependencies across set-operation branches by ordinal'() {
        when:
        Map<String, Object> result = SQLQueryLineageAnalyzer.analyze('''
            SELECT p.id AS entity_id FROM people p
            UNION ALL
            SELECT o.id AS entity_id FROM organisations o
        ''')

        then:
        result.outputs[0].name == 'entity_id'
        result.outputs[0].sourceColumns.toSet() == ['people.id', 'organisations.id'] as Set
        result.tableDependencies*.source.toSet() == ['people', 'organisations'] as Set
    }

    def 'follows a CTE projection through to its base relation'() {
        when:
        Map<String, Object> result = SQLQueryLineageAnalyzer.analyze('''
            WITH selected_people AS (
                SELECT p.id AS entity_id FROM people p
            )
            SELECT s.entity_id AS person_id FROM selected_people s
        ''', 'main.people_view')

        then:
        result.outputs[0].sourceColumns == ['people.id']
        result.outputs[0].unresolvedColumns.isEmpty()
        result.tableDependencies == [[source: 'people', target: 'main.people_view']]
        result.warnings.isEmpty()
    }

    def 'follows chained CTEs and explicit CTE column names'() {
        when:
        Map<String, Object> result = SQLQueryLineageAnalyzer.analyze('''
            WITH first_people(person_key) AS (
                SELECT p.id FROM people p
            ), selected_people AS (
                SELECT f.person_key FROM first_people f
            )
            SELECT s.person_key AS person_id FROM selected_people s
        ''')

        then:
        result.outputs[0].sourceColumns == ['people.id']
        result.sourceRelations == ['people']
        result.warnings.isEmpty()
    }

    def 'follows a derived table projection through to its base relation'() {
        when:
        Map<String, Object> result = SQLQueryLineageAnalyzer.analyze('''
            SELECT d.entity_id AS person_id
            FROM (SELECT p.id AS entity_id FROM people p) d
        ''')

        then:
        result.outputs[0].sourceColumns == ['people.id']
        result.outputs[0].unresolvedColumns.isEmpty()
        result.sourceRelations == ['people']
        result.warnings.isEmpty()
    }

    def 'warns about scalar subquery expression lineage while retaining its table dependency'() {
        when:
        Map<String, Object> result = SQLQueryLineageAnalyzer.analyze('''
            SELECT EXISTS (SELECT 1 FROM archive_people a WHERE a.person_id = p.id) AS has_archive
            FROM people p
        ''', 'main.archive_flag')

        then:
        result.outputs[0].unresolvedColumns*.column == ['subquery']
        result.tableDependencies*.source.toSet() == ['people', 'archive_people'] as Set
        result.warnings.any { it.contains('subquery') }
    }

    def 'detects IN subqueries and includes their source relations in table dependencies'() {
        when:
        Map<String, Object> result = SQLQueryLineageAnalyzer.analyze('''
            SELECT p.id AS person_id
            FROM people p
            WHERE p.id IN (SELECT a.person_id FROM archive_people a)
        ''', 'main.archived_people')

        then:
        result.outputs[0].sourceColumns == ['people.id']
        result.tableDependencies*.source.toSet() == ['people', 'archive_people'] as Set
    }
}
