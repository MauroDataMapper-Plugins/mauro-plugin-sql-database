package org.maurodata.plugin.sql.database

import spock.lang.Specification

class SQLReadQueryValidatorSpec extends Specification {

    def 'accepts one dialect-parsed SELECT or WITH query and preserves its filter'() {
        expect:
        SQLReadQueryValidator.validate(query, squareBracketIdentifiers).toLowerCase(Locale.ROOT).contains('where') &&
            SQLReadQueryValidator.validate(query, squareBracketIdentifiers).contains('= 1')

        where:
        query << [
            'SELECT label, code FROM reference.status WHERE active = 1;',
            'WITH active_status AS (SELECT label, code FROM reference.status WHERE active = 1) SELECT label, code FROM active_status',
            'SELECT `label`, `code` FROM `reference`.`status` WHERE `active` = 1',
            'SELECT [label], [code] FROM [reference].[status] WHERE [active] = 1'
        ]
        squareBracketIdentifiers << [false, false, false, true]
    }

    def 'rejects statements that are not a single read-only SELECT or WITH query'() {
        when:
        SQLReadQueryValidator.validate(query)

        then:
        thrown(IllegalArgumentException)

        where:
        query << [
            'UPDATE reference.status SET label = \'Changed\'',
            'DELETE FROM reference.status',
            'DROP TABLE reference.status',
            'SELECT label INTO copied_status FROM reference.status',
            'SELECT label FROM reference.status; DELETE FROM reference.status',
            'WITH removed AS (DELETE FROM reference.status RETURNING label) SELECT label FROM removed',
            'SELECT * FROM'
        ]
    }

    def 'detects each supported query parameter form in the parsed AST'() {
        expect:
        SQLReadQueryValidator.containsBindParameter(SQLReadQueryValidator.validateSelect("SELECT * FROM records WHERE id = ${parameter}"))

        where:
        parameter << ['?', '?4', '$1', ':recordId', '@recordId', ':1']
    }

    def 'does not detect parameter-like text inside SQL literals, identifiers, comments or system variables'() {
        given:
        def select = SQLReadQueryValidator.validateSelect("SELECT '?', ':name', '@identifier', [@column], @@identity -- ? :ignored @ignored\n", true)

        expect:
        !SQLReadQueryValidator.containsBindParameter(select)
    }
}
