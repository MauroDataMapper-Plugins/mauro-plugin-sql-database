package org.maurodata.plugin.sql.database

import org.maurodata.domain.datamodel.DataClass
import org.maurodata.domain.datamodel.DataElement
import org.maurodata.domain.datamodel.DataModel
import org.maurodata.domain.datamodel.DataType
import org.maurodata.domain.facet.Metadata
import spock.lang.Specification
import spock.lang.TempDir

import java.sql.Connection
import java.sql.PreparedStatement
import java.sql.ResultSet
import java.sql.ResultSetMetaData
import java.nio.file.Files
import java.nio.file.Path

class SQLDatabaseDomainImporterPolicySpec extends Specification {

    @TempDir Path directory

    private SQLDatabaseDomainImporter importer(Path config, Map domainOverrides = [:]) {
        SQLDatabaseDomain domain = Stub(SQLDatabaseDomain) {
            isString(_) >> true
            isInteger(_) >> false
            isDecimal(_) >> false
            isDate(_) >> false
            isDateTime(_) >> false
            isTime(_) >> false
            isLOB(_) >> false
            getACCEPT_ENUMERATION_VALUES() >> 80
        }
        new SQLDatabaseDomainImporter(domain, [yamlConfigPath: config.toString()] + domainOverrides).tap {
            importConfig = SQLDatabaseImportConfig.load(config.toString())
        }
    }

    private List<SQLDatabaseDomainImporter.EnumerationColumns> selections(SQLDatabaseDomainImporter importer, Map rule) {
        DataElement code = new DataElement(label: 'Status_Code', dataType: new DataType(label: 'VARCHAR'),
            metadata: [new Metadata(key: 'distinct_values_count', value: '120')])
        DataElement ordinary = new DataElement(label: 'Description', dataType: new DataType(label: 'VARCHAR'),
            metadata: [new Metadata(key: 'distinct_values_count', value: '5')])
        DataClass table = new DataClass(label: 'Person', dataElements: [code, ordinary])
        importer.determineImportEnumerationColumns(new DataModel(label: 'Clinical'), 'catalog', 'Clinical', table)
    }

    def 'explicit YAML enumeration choices override heuristic and legacy suffix policy'() {
        given:
        Path yaml = directory.resolve('enum.yaml')
        Files.writeString(yaml, '''
'.*':
  '.*':
    '.*':
      enumerationIfLowCardinalityHeuristic: false
    status_code:
      enumeration: true
    description:
      enumeration: false
''')
        def importer = importer(yaml, [enumGivenAdornment: []])

        when:
        def found = selections(importer, [:]).collectMany { it.enumerationColumns }*.label

        then:
        found == ['Status_Code']
    }

    def 'YAML heuristic suppression does not suppress the existing low-cardinality default when absent'() {
        given:
        Path yaml = directory.resolve('default.yaml')
        Files.writeString(yaml, "'.*': {}")
        def importer = importer(yaml)

        when:
        def found = selections(importer, [:]).collectMany { it.enumerationColumns }*.label

        then:
        found.contains('Description')
    }

    def 'first configured count identifier contributes a distinct count query and its configured label'() {
        given:
        Path yaml = directory.resolve('count.yaml')
        Files.writeString(yaml, '''
Clinical:
  Person:
    person_id:
      countIdentifier: true
      countLabel: patient identifier
    alternate_id:
      countIdentifier: true
      countLabel: secondary identifier
''')
        SQLDatabaseDomain domain = Stub(SQLDatabaseDomain) {
            countAll() >> 'COUNT(*)'
            countDistinct(_) >> { String name -> "COUNT(DISTINCT ${name})" }
            valueExpressionAsLabel(_, _) >> { String expression, String label -> "${expression} AS ${label}" }
            countWhere(_, _) >> 'COUNT(*)'
            isLOB(_) >> false
            isString(_) >> false
            isInteger(_) >> false
            isDecimal(_) >> false
            isDate(_) >> false
            isDateTime(_) >> false
            isTime(_) >> false
        }
        def importer = new SQLDatabaseDomainImporter(domain, [yamlConfigPath: yaml.toString()])
        importer.importConfig = SQLDatabaseImportConfig.load(yaml.toString())
        DataElement first = new DataElement(label: 'Person_Id', dataType: new DataType(label: 'integer'))
        DataElement second = new DataElement(label: 'Alternate_Id', dataType: new DataType(label: 'integer'))
        DataClass schema = new DataClass(label: 'Clinical')
        DataClass table = new DataClass(label: 'Person', parentDataClass: schema, dataElements: [first, second])
        importer.originalDatabaseIdentifiers.put(table, 'Person')
        importer.originalDatabaseIdentifiers.put(first, 'person_id')
        importer.originalDatabaseIdentifiers.put(second, 'alternate_id')

        when:
        String query = importer.createImportRowCounts('catalog', 'Clinical', table).first().query

        then:
        query.contains('COUNT(DISTINCT person_id) AS __count_identifier')
        !query.contains('COUNT(DISTINCT alternate_id) AS __count_identifier')
        importer.importConfig.options('Clinical', 'Person', 'Person_Id').countLabel == 'patient identifier'
    }

    def 'enumeration lookup reports per-column checked, matched, and unmatched codes'() {
        given:
        SQLDatabaseImportObserver observer = Mock(SQLDatabaseImportObserver)
        SQLDatabaseDomain domain = Stub(SQLDatabaseDomain) {
            isInteger(_) >> true
            escapeIdentifier(_) >> { String value -> value }
            normaliseEnumerationValueSql(_) >> { String value -> value }
            queryForEnumerationValues(*_) >> 'SELECT lookup values'
            enumerationValuesToMapString(_) >> [A: 'Active', B: '<null>', '<null>': '<null>', '<blank>': '<blank>']
        }
        SQLDatabaseImportConfig config = new SQLDatabaseImportConfig(rules: [
            Clinical: [orders: [status_code: [
                enumLookupTable: 'reference.status', enumDisplayColumn: 'label', enumCodeColumn: 'code'
            ]]]
        ])
        EnumerationLookupResolver resolver = Stub() {
            resolve(*_) >> [A: 'Active']
        }
        SQLDatabaseDomainImporter importer = new SQLDatabaseDomainImporter(domain,
            [runObserver: observer, lookupSourceRuntime: resolver])
        importer.importConfig = config

        DataElement status = new DataElement(label: 'status_code', dataType: new DataType(label: 'integer'))
        DataClass table = new DataClass(label: 'orders', dataElements: [status])
        importer.originalDatabaseIdentifiers.put(table, 'orders')
        importer.originalDatabaseIdentifiers.put(status, 'status_code')

        ResultSetMetaData resultSetMetaData = Stub() {
            getColumnCount() >> 1
            getColumnName(1) >> 'status_code'
        }
        ResultSet resultSet = Stub() {
            getMetaData() >> resultSetMetaData
            next() >>> [true, false]
            getObject(1) >> '{"code_value":"A","description":"Active"}\n{"code_value":"B","description":"<null>"}'
        }
        PreparedStatement statement = Stub() { executeQuery() >> resultSet }
        Connection connection = Stub() { prepareStatement(_) >> statement }

        when:
        DataModel model = new DataModel(label: 'Clinical', dataTypes: [])
        importer.importEnumerationValues(connection, new SQLDatabaseDomainImporter.EnumerationColumns(
            enumerationColumns: [status], dataModel: model, catalogName: 'catalog',
            schemaName: 'Clinical', tableClass: table))

        then:
        1 * observer.registerEnumerationLookup('catalog.Clinical.orders.status_code', 'reference.status', true)
        1 * observer.attemptEnumerationLookup('catalog.Clinical.orders.status_code')
        1 * observer.recordEnumerationLookup('catalog.Clinical.orders.status_code', 2, 1)
        0 * observer.failEnumerationLookup(_, _)
        status.dataType.enumerationValues.collectEntries { [(it.key): it.value] } == [A: 'Active', B: 'B']
    }

    def 'CLI lookup rules match original identifiers, later rules win, and YAML overrides them'() {
        given:
        Path yaml = directory.resolve('empty.yaml')
        Files.writeString(yaml, "'Clinical': {}")
        def importer = importer(yaml, [enumLookupRules: [
            'column=status_code=>first_label,first_code,reference.first',
            'table=orders;column=status_code=>second_label,second_code,SELECT second_label, second_code FROM reference.status WHERE enabled = 1'
        ]])
        DataElement status = new DataElement(label: 'Status_Code', dataType: new DataType(label: 'VARCHAR'),
            metadata: [new Metadata(key: 'distinct_values_count', value: '120')])
        DataClass table = new DataClass(label: 'Orders', dataElements: [status])
        importer.originalDatabaseIdentifiers.put(table, 'orders')
        importer.originalDatabaseIdentifiers.put(status, 'status_code')

        when: 'a matching command-line rule explicitly selects the high-cardinality column'
        List<String> found = importer.determineImportEnumerationColumns(new DataModel(label: 'Clinical'), 'catalog', 'Clinical', table)
            .collectMany { it.enumerationColumns }*.label
        Map<String, Object> cliSettings = importer.lookupSettings('Clinical', table, status)

        then:
        found == ['Status_Code']
        cliSettings.display == 'second_label'
        cliSettings.value == 'second_code'
        cliSettings.table == 'SELECT second_label, second_code FROM reference.status WHERE enabled = 1'
        cliSettings.useLookup

        when: 'YAML provides overlapping values'
        importer.importConfig = new SQLDatabaseImportConfig(rules: [
            Clinical: [Orders: [Status_Code: [
                enumDisplayColumn: 'yaml_label', enumCodeColumn: 'yaml_code',
                enumLookupTable: 'SELECT yaml_label, yaml_code FROM reference.status WHERE active = 1',
                enumLookupEnabled: false
            ]]]
        ])
        Map<String, Object> yamlSettings = importer.lookupSettings('Clinical', table, status)

        then:
        yamlSettings.display == 'yaml_label'
        yamlSettings.value == 'yaml_code'
        yamlSettings.table == 'SELECT yaml_label, yaml_code FROM reference.status WHERE active = 1'
        !yamlSettings.useLookup
    }

    def 'lookup query rules preserve the complete filtered query for source execution'() {
        given:
        Path yaml = directory.resolve('query.yaml')
        Files.writeString(yaml, "'Clinical': {}")
        SQLDatabaseDomain domain = Stub(SQLDatabaseDomain) {
            escapeIdentifier(_) >> { String identifier -> '[' + identifier + ']' }
            normaliseEnumerationValueSql(_) >> { String expression -> expression }
            normaliseEnumerationLookupValueSql(_) >> { String expression -> expression }
        }
        def importer = new SQLDatabaseDomainImporter(domain, [yamlConfigPath: yaml.toString(), enumLookupRules: [
            'schema=Clinical;table=Orders;column=status_code=>label,code,SELECT label, code FROM reference.status WHERE active = 1'
        ]])
        importer.importConfig = new SQLDatabaseImportConfig(rules: [:])
        DataElement status = new DataElement(label: 'Status_Code', dataType: new DataType(label: 'VARCHAR'))
        DataClass table = new DataClass(label: 'Orders', dataElements: [status])
        importer.originalDatabaseIdentifiers.put(table, 'Orders')
        importer.originalDatabaseIdentifiers.put(status, 'status_code')

        when:
        Map<String, Object> settings = importer.lookupSettings('Clinical', table, status)
        String expression = importer.lookupDescriptionExpression(settings, 'status_code')

        then:
        settings.useLookup
        settings.table == 'SELECT label, code FROM reference.status WHERE active = 1'
        SQLReadQueryValidator.validate(settings.table).contains('WHERE active = 1')
        expression == '[status_code]'
    }

    def 'last matching CLI lookup rule drives enumeration and summary SQL through the importer'() {
        given:
        Map<String, Object> captured = [lookupTables: [], enumerationDescriptions: [], summaryDescriptions: [],
            enumerationValues: [A: 'A', B: 'B'], summaryValues: [A: 2L, B: 1L]]
        SQLDatabaseDomain domain = enumerationQueryDomain(captured)
        SQLDatabaseImportObserver observer = Mock(SQLDatabaseImportObserver)
        EnumerationLookupResolver resolver = Stub() {
            resolve(*_) >> [A: 'Rule Active', B: 'Rule Blocked']
        }
        SQLDatabaseDomainImporter importer = new SQLDatabaseDomainImporter(domain, [runObserver: observer,
            lookupSourceRuntime: resolver,
            enumLookupRules: [
                'column=status_code=>first_label,first_code,reference.first',
                'schema=Clinical;table=Orders;column=status_code=>rule_label,rule_code,SELECT rule_label, rule_code FROM reference.status WHERE active = 1'
            ]])
        importer.importConfig = new SQLDatabaseImportConfig(rules: [:])
        DataElement status = new DataElement(label: 'Status_Code', dataType: new DataType(label: 'VARCHAR'), metadata: [
            new Metadata(key: 'distinct_values_count', value: '2'),
            new Metadata(key: 'notNullValuesCount', value: '9'),
            new Metadata(key: 'rowCount', value: '12')
        ])
        DataClass table = new DataClass(label: 'Orders', dataElements: [status])
        DataModel dataModel = new DataModel(label: 'Clinical')
        importer.originalDatabaseIdentifiers.put(table, 'Orders')
        importer.originalDatabaseIdentifiers.put(status, 'status_code')
        Connection connection = enumerationQueryConnection(
            ['status_code'], ['ignored enumeration result'], ['status_code'], ['{"status_code":"{\\"Active\\":2,\\"Blocked\\":1}"}'])

        when:
        List<SQLDatabaseDomainImporter.EnumerationColumns> selections = importer.determineImportEnumerationColumns(dataModel, 'catalog', 'Clinical', table)
        importer.importEnumerationValues(connection, new SQLDatabaseDomainImporter.EnumerationColumns(
            enumerationColumns: selections.collectMany { it.enumerationColumns }, dataModel: dataModel,
            catalogName: 'catalog', schemaName: 'Clinical', tableClass: table))
        importer.importSummaryMetadataForEnumerations(connection, new SQLDatabaseDomainImporter.SummaryMetadataForEnumerations(
            enumerationColumns: [status], catalogName: 'catalog', schemaName: 'Clinical', tableClass: table))

        then:
        selections.collectMany { it.enumerationColumns }*.label == ['Status_Code']
        status.dataType.dataTypeKind == DataType.DataTypeKind.ENUMERATION_TYPE
        status.dataType.enumerationValues.collectEntries { [(it.key): it.value] } == [A: 'Rule Active', B: 'Rule Blocked']
        captured.lookupTables == []
        captured.enumerationDescriptions == ['status_code']
        captured.summaryDescriptions == ['status_code']
        !status.summaryMetadata.isEmpty()
        1 * observer.registerEnumerationLookup('catalog.Clinical.Orders.Status_Code',
            'SELECT rule_label, rule_code FROM reference.status WHERE active = 1', true)
        1 * observer.attemptEnumerationLookup('catalog.Clinical.Orders.Status_Code')
        1 * observer.recordEnumerationLookup('catalog.Clinical.Orders.Status_Code', 2, 2)
        0 * observer.failEnumerationLookup(_, _)
    }

    def 'YAML can disable lookup without removing the rule-selected enumeration, and can explicitly veto it'() {
        given:
        Map<String, Object> captured = [lookupTables: [], enumerationDescriptions: [], summaryDescriptions: [],
            enumerationValues: [A: 'A', B: 'B'], summaryValues: [:]]
        SQLDatabaseDomain domain = enumerationQueryDomain(captured)
        SQLDatabaseImportObserver observer = Mock(SQLDatabaseImportObserver)
        SQLDatabaseDomainImporter importer = new SQLDatabaseDomainImporter(domain, [runObserver: observer,
            enumLookupRules: ['column=status_code=>cli_label,cli_code,reference.cli_status']])
        importer.importConfig = new SQLDatabaseImportConfig(rules: [
            Clinical: [Orders: [Status_Code: [
                enumDisplayColumn: 'yaml_label', enumCodeColumn: 'yaml_code',
                enumLookupTable: 'SELECT yaml_label, yaml_code FROM reference.status WHERE active = 1',
                enumLookupEnabled: false
            ]]]
        ])
        DataElement status = new DataElement(label: 'Status_Code', dataType: new DataType(label: 'VARCHAR'), metadata: [
            new Metadata(key: 'distinct_values_count', value: '120')
        ])
        DataClass table = new DataClass(label: 'Orders', dataElements: [status])
        DataModel dataModel = new DataModel(label: 'Clinical')
        importer.originalDatabaseIdentifiers.put(table, 'Orders')
        importer.originalDatabaseIdentifiers.put(status, 'status_code')
        Connection connection = enumerationQueryConnection(['status_code'], ['ignored enumeration result'])

        when:
        List<SQLDatabaseDomainImporter.EnumerationColumns> selections = importer.determineImportEnumerationColumns(dataModel, 'catalog', 'Clinical', table)
        importer.importEnumerationValues(connection, new SQLDatabaseDomainImporter.EnumerationColumns(
            enumerationColumns: selections.collectMany { it.enumerationColumns }, dataModel: dataModel,
            catalogName: 'catalog', schemaName: 'Clinical', tableClass: table))

        then:
        selections.collectMany { it.enumerationColumns }*.label == ['Status_Code']
        status.dataType.dataTypeKind == DataType.DataTypeKind.ENUMERATION_TYPE
        status.dataType.enumerationValues.collectEntries { [(it.key): it.value] } == [A: 'A', B: 'B']
        captured.lookupTables.empty
        captured.enumerationDescriptions == ['status_code']
        1 * observer.registerEnumerationLookup('catalog.Clinical.Orders.Status_Code',
            'SELECT yaml_label, yaml_code FROM reference.status WHERE active = 1', false)
        0 * observer.attemptEnumerationLookup(_)
        0 * observer.recordEnumerationLookup(_, _, _)
        0 * observer.failEnumerationLookup(_, _)

        when: 'YAML explicitly marks the column as not enumerated'
        importer.importConfig = new SQLDatabaseImportConfig(rules: [
            Clinical: [Orders: [Status_Code: [enumeration: false, enumLookupEnabled: false]]]
        ])

        then:
        importer.determineImportEnumerationColumns(dataModel, 'catalog', 'Clinical', table).collectMany { it.enumerationColumns }.empty
    }

    def 'lookup-rule candidates still pass through near-unique profile checks'() {
        given:
        Path yaml = directory.resolve('quality.yaml')
        Files.writeString(yaml, "'Clinical': {}")
        def importer = importer(yaml, [enumLookupRules: ['column=status_code=>label,code,reference.status']])
        DataElement status = new DataElement(label: 'Status_Code', dataType: new DataType(label: 'VARCHAR'), metadata: [
            new Metadata(key: 'distinct_values_count', value: '3'),
            new Metadata(key: 'notNullValuesCount', value: '3'),
            new Metadata(key: 'rowCount', value: '3')
        ])
        DataClass table = new DataClass(label: 'Orders', dataElements: [status])

        when:
        List<SQLDatabaseDomainImporter.EnumerationColumns> selections = importer.determineImportEnumerationColumns(
            new DataModel(label: 'Clinical'), 'catalog', 'Clinical', table)

        then:
        selections.collectMany { it.enumerationColumns }.empty
    }

    def 'enum-ignore still excludes a column matched by a lookup rule'() {
        given:
        Path yaml = directory.resolve('ignore.yaml')
        Files.writeString(yaml, "'Clinical': {}")
        def importer = importer(yaml, [enumLookupRules: ['column=status_code=>label,code,reference.status'], enumIgnoreColumn: ['Status_Code']])
        DataElement status = new DataElement(label: 'Status_Code', dataType: new DataType(label: 'VARCHAR'), metadata: [
            new Metadata(key: 'distinct_values_count', value: '2'),
            new Metadata(key: 'notNullValuesCount', value: '9'),
            new Metadata(key: 'rowCount', value: '12')
        ])
        DataClass table = new DataClass(label: 'Orders', dataElements: [status])

        when:
        List<SQLDatabaseDomainImporter.EnumerationColumns> selections = importer.determineImportEnumerationColumns(
            new DataModel(label: 'Clinical'), 'catalog', 'Clinical', table)

        then:
        selections.collectMany { it.enumerationColumns }.empty
    }

    private SQLDatabaseDomain enumerationQueryDomain(Map<String, Object> captured) {
        Stub(SQLDatabaseDomain) {
            getNAMESPACE() >> 'test.namespace'
            isString(_) >> true
            isInteger(_) >> false
            isDecimal(_) >> false
            isDate(_) >> false
            isDateTime(_) >> false
            isTime(_) >> false
            isLOB(_) >> false
            escapeIdentifier(_) >> { String value -> value }
            normaliseEnumerationValueSql(_) >> { String value -> value }
            normaliseEnumerationLookupValueSql(_) >> { String value -> value }
            lookupCodeDescriptionSql(*_) >> { String display, String value, String table, String identifier ->
                captured.lookupTables << table
                "LOOKUP(${table})"
            }
            queryForEnumerationValues(*_) >> { String catalog, String schema, String table, String column, String code, String description, long max ->
                captured.enumerationDescriptions << description
                'ENUMERATION_QUERY'
            }
            queryForSummaryMetadataForEnumerations(*_) >> { String catalog, String schema, String table, String column, String description, String count, long max ->
                captured.summaryDescriptions << description
                'SUMMARY_QUERY'
            }
            enumerationValuesToMapString(_) >> { captured.enumerationValues }
            enumerationSummaryMetadataValuesToMapLong(_) >> { captured.summaryValues }
            countColumn(_) >> { String column -> "COUNT(${column})" }
            greatest(_, _) >> { String left, String right -> "GREATEST(${left}, ${right})" }
        }
    }

    private Connection enumerationQueryConnection(List<String> enumerationColumns, List<String> enumerationValues,
                                                  List<String> summaryColumns = null, List<String> summaryValues = null) {
        PreparedStatement enumerationStatement = Stub() {
            executeQuery() >> resultSet(enumerationColumns, enumerationValues)
        }
        PreparedStatement summaryStatement = Stub() {
            executeQuery() >> resultSet(summaryColumns ?: enumerationColumns, summaryValues ?: enumerationValues)
        }
        Stub(Connection) {
            prepareStatement(_) >>> [enumerationStatement, summaryStatement]
        }
    }

    private ResultSet resultSet(List<String> columns, List<String> values) {
        ResultSetMetaData metadata = Stub() {
            getColumnCount() >> columns.size()
            getColumnName(_) >> { int index -> columns[index - 1] }
        }
        Stub(ResultSet) {
            getMetaData() >> metadata
            next() >>> [true, false]
            getObject(_) >> { int index -> values[index - 1] }
        }
    }
}
