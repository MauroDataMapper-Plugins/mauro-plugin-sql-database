package org.maurodata.plugin.sql.database.source

import groovy.transform.CompileStatic
import org.yaml.snakeyaml.LoaderOptions
import org.yaml.snakeyaml.Yaml
import org.yaml.snakeyaml.constructor.SafeConstructor

import java.nio.file.Files
import java.nio.file.Path
import java.util.regex.Matcher
import java.util.regex.Pattern

/** Reads named source definitions without interpreting arbitrary YAML object tags. */
@CompileStatic
final class SourceConnectionsConfig {
    private static final Pattern ENV_REFERENCE = Pattern.compile(/^\$\{env:([A-Za-z_][A-Za-z0-9_]*)}$/)

    final Map<String, SourceConnectionDefinition> connections

    private SourceConnectionsConfig(Map<String, SourceConnectionDefinition> connections) {
        this.connections = Collections.unmodifiableMap(new LinkedHashMap<>(connections))
    }

    static SourceConnectionsConfig load(String fileName) {
        if (!fileName?.trim()) throw new IllegalArgumentException('Connections YAML file is required')
        Path requestedPath = Path.of(fileName).toAbsolutePath().normalize()
        if (!Files.isRegularFile(requestedPath) || !Files.isReadable(requestedPath)) {
            throw new IllegalArgumentException("Connections YAML file is not readable: $requestedPath")
        }
        Path path
        try {
            path = requestedPath.toRealPath()
        } catch (IOException exception) {
            throw new IllegalArgumentException("Unable to resolve connections YAML file: $requestedPath", exception)
        }
        Path configDirectory = path.parent

        Object document
        try {
            LoaderOptions options = new LoaderOptions()
            options.setAllowDuplicateKeys(false)
            Files.newBufferedReader(path).withCloseable { reader ->
                document = new Yaml(new SafeConstructor(options)).load(reader)
            }
        } catch (Exception exception) {
            throw new IllegalArgumentException("Unable to read connections YAML '$path' (${exception.class.simpleName})")
        }
        if (!(document instanceof Map)) throw new IllegalArgumentException('Connections YAML must have a root mapping')

        Set<String> rootFields = ((Map) document).keySet().collect { Object key -> key.toString() } as Set<String>
        rootFields.remove('connections')
        if (rootFields) throw new IllegalArgumentException("Connections YAML has unsupported top-level fields: ${rootFields.toList().sort().join(', ')}")

        Object rawConnections = ((Map) document).get('connections')
        if (!(rawConnections instanceof Map) || ((Map) rawConnections).isEmpty()) {
            throw new IllegalArgumentException("Connections YAML must contain a non-empty 'connections' mapping")
        }

        Map<String, SourceConnectionDefinition> definitions = new LinkedHashMap<>()
        ((Map) rawConnections).each { Object rawName, Object rawDefinition ->
            String name = rawName?.toString()?.trim()
            if (!name) throw new IllegalArgumentException('Connection names must not be empty')
            if (!(rawDefinition instanceof Map)) throw new IllegalArgumentException("Connection '$name' must be a mapping")
            Map definition = (Map) rawDefinition
            Set<String> unexpectedFields = definition.keySet().collect { Object key -> key.toString() } as Set<String>
            unexpectedFields.removeAll(['type', 'settings'])
            if (unexpectedFields) {
                throw new IllegalArgumentException("Connection '$name' has unsupported fields: ${unexpectedFields.toList().sort().join(', ')}")
            }
            String type = definition.get('type')?.toString()?.trim()?.toLowerCase(Locale.ROOT)
            if (!type) throw new IllegalArgumentException("Connection '$name' must specify a type")
            Object rawSettings = definition.get('settings')
            if (!(rawSettings instanceof Map)) throw new IllegalArgumentException("Connection '$name' must contain a settings mapping")
            Map<String, Object> settings = new LinkedHashMap<>()
            ((Map) rawSettings).each { Object key, Object value ->
                if (!(key instanceof String) || !key.toString().trim()) {
                    throw new IllegalArgumentException("Connection '$name' has an invalid settings key")
                }
                if (value instanceof Map || value instanceof Collection || value?.getClass()?.isArray()) {
                    throw new IllegalArgumentException("Connection '$name' setting '$key' must be a scalar value")
                }
                if (key.toString().equalsIgnoreCase('url') || key.toString().equalsIgnoreCase('jdbcUrl') ||
                    key.toString().equalsIgnoreCase('connectionString') || key.toString().equalsIgnoreCase('properties') ||
                    key.toString().equalsIgnoreCase('jdbcProperties')) {
                    throw new IllegalArgumentException("Connection '$name' setting '$key' is not supported; use typed connection settings")
                }
                Object resolvedValue = resolveEnvironmentValue(value, name, key.toString())
                if (key.toString() == 'path' && type in ['file', 'query'] && resolvedValue != null && resolvedValue.toString().trim()) {
                    Path configuredPath = Path.of(resolvedValue.toString())
                    if (!configuredPath.isAbsolute()) configuredPath = configDirectory.resolve(configuredPath)
                    resolvedValue = configuredPath.toAbsolutePath().normalize().toString()
                }
                settings[key.toString()] = resolvedValue
            }
            definitions[name] = new SourceConnectionDefinition(name, type, settings)
        }
        new SourceConnectionsConfig(definitions)
    }

    SourceConnectionDefinition get(String name) {
        SourceConnectionDefinition definition = connections[name]
        if (definition == null) throw new IllegalArgumentException("Connection '$name' is not defined in the connections YAML")
        definition
    }

    private static Object resolveEnvironmentValue(Object value, String connectionName, String settingName) {
        if (!(value instanceof String)) return value
        Matcher matcher = ENV_REFERENCE.matcher((String) value)
        if (!matcher.matches()) return value
        String variableName = matcher.group(1)
        String resolved = System.getenv(variableName)
        if (resolved == null) {
            throw new IllegalArgumentException("Environment variable '$variableName' referenced by connection '$connectionName' setting '$settingName' is not set")
        }
        resolved
    }
}
