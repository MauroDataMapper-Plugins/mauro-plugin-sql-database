package org.maurodata.plugin.sql.database.source

import groovy.transform.CompileStatic
import org.maurodata.plugin.sql.database.SQLDatabaseDomain
import org.maurodata.plugin.sql.database.databricks.DatabricksSQLDatabaseDomain
import org.maurodata.plugin.sql.database.duckdb.DuckDBFileSQLDatabaseDomain
import org.maurodata.plugin.sql.database.oracle.OracleSQLDatabaseDomain
import org.maurodata.plugin.sql.database.sqlserver.SQLServerSQLDatabaseDomain

/** Maps named, typed YAML settings onto the existing dialect connection implementations. */
@CompileStatic
final class SQLSourceConnectionFactory {
    private static final Map<String, Set<String>> ALLOWED_SETTINGS = [
        sqlserver: ['host', 'port', 'database', 'username', 'password', 'domain',
                    'authenticationScheme', 'integratedSecurity', 'ssl', 'serverInstance'] as Set<String>,
        oracle: ['host', 'port', 'service', 'username', 'password'] as Set<String>,
        databricks: ['host', 'port', 'catalog', 'httpPath', 'defaultSchema', 'ssl', 'accessToken'] as Set<String>,
        file: ['path', 'catalog', 'firstRowIsHeader', 'detectTypes', 'headers'] as Set<String>,
        query: ['path', 'connection'] as Set<String>
    ]

    private SQLSourceConnectionFactory() {}

    static SQLDatabaseDomain createDomain(SourceConnectionDefinition definition) {
        validateSettings(definition)
        switch (definition.type) {
            case 'sqlserver': return new SQLServerSQLDatabaseDomain()
            case 'oracle': return new OracleSQLDatabaseDomain()
            case 'databricks': return new DatabricksSQLDatabaseDomain()
            case 'file': return new DuckDBFileSQLDatabaseDomain()
            default: throw new IllegalArgumentException("Unsupported source type '${definition.type}'")
        }
    }

    static String catalogName(SourceConnectionDefinition definition) {
        validateSettings(definition)
        if (definition.type == 'file') return (definition.settings.catalog ?: definition.name).toString()
        String key = definition.type == 'oracle' ? 'service' :
            (definition.type == 'databricks' ? 'catalog' : 'database')
        String name = definition.settings[key]?.toString()?.trim()
        if (!name) throw new IllegalArgumentException("Connection '${definition.name}' requires setting '${key}'")
        name
    }

    static Map<String, Object> datasourceParameters(SourceConnectionDefinition definition) {
        validateSettings(definition)
        Map<String, Object> source = definition.settings
        Map<String, Object> parameters = [:]
        if (source.host != null) parameters.databaseHost = source.host
        if (source.port != null) parameters.databasePort = integer(source.port, definition, 'port')
        if (source.username != null) parameters.username = source.username
        if (source.password != null) parameters.password = source.password

        switch (definition.type) {
            case 'sqlserver':
                if (source.domain != null) parameters.domain = source.domain
                if (source.authenticationScheme != null) parameters.authenticationScheme = source.authenticationScheme
                if (source.integratedSecurity != null) parameters.integratedSecurity = bool(source.integratedSecurity, definition, 'integratedSecurity')
                if (source.ssl != null) parameters.databaseSSL = bool(source.ssl, definition, 'ssl')
                if (source.serverInstance != null) parameters.serverInstance = source.serverInstance
                break
            case 'databricks':
                parameters.serverHostname = source.host
                parameters.port = source.port == null ? 443 : integer(source.port, definition, 'port')
                parameters.httpPath = source.httpPath
                parameters.defaultSchema = source.defaultSchema
                parameters.ssl = source.ssl == null ? null : bool(source.ssl, definition, 'ssl')
                parameters.accessToken = source.accessToken
                break
            case 'oracle':
                break
            case 'file':
                parameters.sourcePath = source.path
                parameters.delimitedFirstRowIsHeader = source.firstRowIsHeader == null ? true : bool(source.firstRowIsHeader, definition, 'firstRowIsHeader')
                parameters.delimitedDetectTypes = source.detectTypes == null ? true : bool(source.detectTypes, definition, 'detectTypes')
                parameters.delimitedHeaders = source.headers?.toString()
                break
            default:
                throw new IllegalArgumentException("Unsupported source type '${definition.type}'")
        }
        parameters
    }

    static void validateSettings(SourceConnectionDefinition definition) {
        Set<String> allowed = ALLOWED_SETTINGS[definition.type]
        if (allowed == null) throw new IllegalArgumentException("Unsupported source type '${definition.type}'")
        List<String> unknown = definition.settings.keySet().findAll { String name -> !allowed.contains(name) }.sort()
        if (unknown) throw new IllegalArgumentException("Connection '${definition.name}' has unsupported '${definition.type}' settings: ${unknown.join(', ')}")
        if (definition.type == 'file' || definition.type == 'query') requireValue(definition, 'path')
        if (definition.type == 'query') requireValue(definition, 'connection')
        if (definition.type == 'databricks') {
            requireValue(definition, 'host')
            requireValue(definition, 'httpPath')
            requireValue(definition, 'accessToken')
        }
    }

    private static void requireValue(SourceConnectionDefinition definition, String setting) {
        if (!definition.settings[setting]?.toString()?.trim()) {
            throw new IllegalArgumentException("Connection '${definition.name}' requires setting '${setting}'")
        }
    }

    private static Integer integer(Object value, SourceConnectionDefinition definition, String setting) {
        try {
            Integer parsed = value instanceof Number ? ((Number) value).intValue() : Integer.valueOf(value.toString())
            if (parsed < 1 || parsed > 65535) throw new NumberFormatException('out of range')
            parsed
        } catch (Exception ignored) {
            throw new IllegalArgumentException("Connection '${definition.name}' setting '${setting}' must be an integer between 1 and 65535")
        }
    }

    private static Boolean bool(Object value, SourceConnectionDefinition definition, String setting) {
        if (value instanceof Boolean) return (Boolean) value
        String text = value?.toString()?.trim()?.toLowerCase(Locale.ROOT)
        if (text in ['true', 'false']) return Boolean.valueOf(text)
        throw new IllegalArgumentException("Connection '${definition.name}' setting '${setting}' must be true or false")
    }
}
