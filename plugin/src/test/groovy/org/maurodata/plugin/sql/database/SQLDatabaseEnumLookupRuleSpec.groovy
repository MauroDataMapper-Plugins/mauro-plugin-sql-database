package org.maurodata.plugin.sql.database

import spock.lang.Specification

class SQLDatabaseEnumLookupRuleSpec extends Specification {

    def 'parses column-only, table-and-column, and schema-table-column selectors'() {
        expect:
        SQLDatabaseEnumLookupRule.parse('column=status_.*=>label,code,reference.status').matches('clinical', 'orders', 'STATUS_CODE')
        SQLDatabaseEnumLookupRule.parse('table=orders;column=status_.*=>label,code,reference.status').matches('clinical', 'ORDERS', 'status_code')
        SQLDatabaseEnumLookupRule.parse('schema=clinical;table=orders;column=status_.*=>label,code,reference.status')
            .matches('CLINICAL', 'ORDERS', 'STATUS_CODE')
    }

    def 'uses full-name case-insensitive regex matching and preserves query commas'() {
        when:
        SQLDatabaseEnumLookupRule rule = SQLDatabaseEnumLookupRule.parse(
            'schema=clinical;column=status_code=>display_name,code,SELECT display_name, code FROM ref.status WHERE active = 1')

        then:
        rule.matches('Clinical', 'orders', 'Status_Code')
        rule.lookupTable == 'SELECT display_name, code FROM ref.status WHERE active = 1'
        !rule.matches('Clinical', 'orders', 'other_status_code')
    }

    def 'allows a semicolon in a regex when escaped'() {
        expect:
        SQLDatabaseEnumLookupRule.parse('schema=clinical\\;archive;column=status=>label,code,ref.status')
            .matches('clinical;archive', 'orders', 'status')
    }

    def 'rejects missing column selector, unknown scopes, and malformed mappings'() {
        when:
        SQLDatabaseEnumLookupRule.parse(specification)

        then:
        thrown(IllegalArgumentException)

        where:
        specification << [
            'table=orders=>label,code,ref.status',
            'catalog=clinical;column=status=>label,code,ref.status',
            'table=orders;schema=clinical;column=status=>label,code,ref.status',
            'column==>label,code,ref.status',
            'column=status=>label,code',
            'column=[=>label,code,ref.status'
        ]
    }
}
