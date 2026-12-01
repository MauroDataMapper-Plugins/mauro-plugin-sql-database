package org.maurodata.plugin.sql.database.databricks

import spock.lang.Specification

class DatabricksConnectionUrlSpec extends Specification {

    def 'builds a Databricks JDBC URL with documented optional properties'() {
        expect:
        DatabricksConnectionUrl.build('adb-123.azuredatabricks.net', 443, null, null,
            '/sql/1.0/warehouses/abc') ==
            'jdbc:databricks://adb-123.azuredatabricks.net:443;HttpPath=/sql/1.0/warehouses/abc'
        DatabricksConnectionUrl.build('adb-123.azuredatabricks.net', 443, 'default', true,
            '/sql/1.0/warehouses/abc') ==
            'jdbc:databricks://adb-123.azuredatabricks.net:443/default;HttpPath=/sql/1.0/warehouses/abc;SSL=1'
    }

    def 'rejects a hostname that attempts to supply a JDBC URL or properties'() {
        when:
        DatabricksConnectionUrl.build(host, 443, null, null, '/sql/1.0/warehouses/abc')

        then:
        thrown(IllegalArgumentException)

        where:
        host << ['jdbc:databricks://host', 'host;SSL=0', 'host?AuthMech=0', 'host/path']
    }

    def 'rejects invalid ports, schemas and HTTP paths'() {
        when:
        DatabricksConnectionUrl.build(host, port, schema, true, path)

        then:
        thrown(IllegalArgumentException)

        where:
        host                       | port | schema          | path
        'adb.example.com'          | 0    | null            | '/sql/path'
        'adb.example.com'          | 443  | 'bad/schema'    | '/sql/path'
        'adb.example.com'          | 443  | 'schema;SSL=0'   | '/sql/path'
        'adb.example.com'          | 443  | null            | '/sql/path;SSL=0'
        'adb.example.com'          | 443  | null            | '/sql/path?AuthMech=0'
        'adb.example.com'          | 443  | null            | 'sql/path'
    }
}
