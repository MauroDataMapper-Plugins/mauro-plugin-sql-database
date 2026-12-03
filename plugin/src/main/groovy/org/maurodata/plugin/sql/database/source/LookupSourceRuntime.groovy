package org.maurodata.plugin.sql.database.source

import groovy.transform.CompileStatic
import org.maurodata.plugin.sql.database.SQLDatabaseDomain
import org.maurodata.plugin.sql.database.EnumerationLookupResolver
import org.maurodata.plugin.sql.database.SQLReadQueryValidator

import javax.sql.DataSource
import java.sql.Connection
import java.sql.PreparedStatement
import java.sql.ResultSet

/** Executes enumeration lookups against a named source, falling back only for absent relations. */
@CompileStatic
class LookupSourceRuntime implements EnumerationLookupResolver {
    final String name
    final SQLDatabaseDomain domain
    final DataSource dataSource
    final Map<String, Object> parameters
    final String catalogName

    LookupSourceRuntime(String name, SQLDatabaseDomain domain, DataSource dataSource,
                        Map<String, Object> parameters, String catalogName) {
        this.name = name
        this.domain = domain
        this.dataSource = dataSource
        this.parameters = parameters
        this.catalogName = catalogName
    }

    @Override
    Map<String, String> resolve(Connection sourceConnection, SQLDatabaseDomain sourceDomain,
                                String sourceCatalog, String lookup, String displayColumn, String valueColumn) {
        if (isQuery(lookup)) {
            if (dataSource == null) {
                return execute(sourceConnection, sourceDomain, sourceCatalog, lookup, displayColumn, valueColumn)
            }
            return executeExternal(lookup, displayColumn, valueColumn)
        }

        List<String> parts = lookup?.trim()?.split(/\./, -1) as List<String>
        if (parts == null || parts.size() != 2 || parts.any { String part -> !part.trim() }) {
            throw new IllegalArgumentException("Lookup table must be schema.table: '${lookup}'")
        }
        String schema = parts[0].trim()
        String table = parts[1].trim()

        if (dataSource != null && relationExists(domain, dataSource, parameters, catalogName, schema, table)) {
            return executeRelation(domain, dataSource, parameters, catalogName, schema, table, displayColumn, valueColumn)
        }
        if (sourceDomain.relationExists(sourceConnection, sourceCatalog, schema, table)) {
            return executeRelation(sourceDomain, sourceConnection, sourceCatalog, schema, table, displayColumn, valueColumn)
        }
        throw new IllegalArgumentException("Enumeration lookup table '${lookup}' was not found in lookup source '${name}' or the source being catalogued")
    }

    private Map<String, String> executeExternal(String query, String displayColumn, String valueColumn) {
        Connection connection = domain.getConnection(dataSource, parameters)
        try {
            execute(connection, domain, catalogName, query, displayColumn, valueColumn)
        } finally {
            connection.close()
        }
    }

    private static boolean relationExists(SQLDatabaseDomain domain, DataSource dataSource,
                                          Map<String, Object> parameters, String catalog,
                                          String schema, String table) {
        if (domain.virtualRelations.containsKey(SQLDatabaseDomain.virtualRelationKey(schema, table))) return true
        Connection connection = domain.getConnection(dataSource, parameters)
        try {
            domain.relationExists(connection, catalog, schema, table)
        } finally {
            connection.close()
        }
    }

    private static Map<String, String> executeRelation(SQLDatabaseDomain domain, DataSource dataSource,
                                                       Map<String, Object> parameters, String catalog,
                                                       String schema, String table, String displayColumn,
                                                       String valueColumn) {
        Connection connection = domain.getConnection(dataSource, parameters)
        try {
            executeRelation(domain, connection, catalog, schema, table, displayColumn, valueColumn)
        } finally {
            connection.close()
        }
    }

    private static Map<String, String> executeRelation(SQLDatabaseDomain domain, Connection connection,
                                                       String catalog, String schema, String table,
                                                       String displayColumn, String valueColumn) {
        String sql = 'SELECT ' + domain.escapeIdentifier(valueColumn) + ' AS ' +
            domain.escapeIdentifier('__lookup_value') + ', ' + domain.escapeIdentifier(displayColumn) + ' AS ' +
            domain.escapeIdentifier('__lookup_display') + ' FROM ' + domain.pathToTable(catalog, schema, table)
        execute(connection, domain, catalog, sql, '__lookup_display', '__lookup_value')
    }

    private static Map<String, String> execute(Connection connection, SQLDatabaseDomain domain,
                                               String catalog, String query, String displayColumn,
                                               String valueColumn) {
        String sql = SQLReadQueryValidator.validate(query, domain.lookupQueryUsesSquareBracketIdentifiers())
        PreparedStatement statement = connection.prepareStatement(sql)
        try {
            ResultSet results = statement.executeQuery()
            try {
                int displayIndex = findColumn(results, displayColumn)
                int valueIndex = findColumn(results, valueColumn)
                Map<String, String> mappings = new LinkedHashMap<>()
                while (results.next()) {
                    String code = normaliseCode(results.getObject(valueIndex))
                    Object displayObject = results.getObject(displayIndex)
                    String display = displayObject == null ? '<null>' : displayObject.toString().replace('\u0000', '�')
                    if (isMissingValue(code) || isMissingValue(display)) continue
                    if (!mappings.containsKey(code)) mappings[code] = display
                }
                mappings
            } finally {
                results.close()
            }
        } finally {
            statement.close()
        }
    }

    private static int findColumn(ResultSet results, String requested) {
        for (int index = 1; index <= results.metaData.columnCount; index++) {
            String label = results.metaData.getColumnLabel(index)
            if (label?.equalsIgnoreCase(requested)) return index
        }
        throw new IllegalArgumentException("Lookup query did not expose the configured column '${requested}'")
    }

    private static boolean isQuery(String value) {
        value != null && value ==~ /(?is)^\s*(select|with)\b.*/
    }

    private static String normaliseCode(Object value) {
        if (value == null) return '<null>'
        String stringValue = value.toString().replace('\u0000', '�')
        stringValue = stringValue.trim()
        if (!stringValue) return '<blank>'
        stringValue.replace('\\', '\\\\')
    }

    private static boolean isMissingValue(String value) {
        value == null || value.trim().isEmpty() || value.trim().equalsIgnoreCase('<null>') || value.trim().equalsIgnoreCase('<blank>')
    }
}
