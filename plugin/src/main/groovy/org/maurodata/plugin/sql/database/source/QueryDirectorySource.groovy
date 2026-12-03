package org.maurodata.plugin.sql.database.source

import groovy.transform.CompileStatic
import org.maurodata.plugin.sql.database.SQLDatabaseDomain
import org.maurodata.plugin.sql.database.SQLReadQueryValidator

import java.nio.file.Files
import java.nio.file.Path
import java.sql.Connection
import java.sql.PreparedStatement
import java.sql.ResultSet
import java.sql.ResultSetMetaData
import java.sql.SQLException

/** Validated SQL files exposed as virtual relations for one catalogue run. */
@CompileStatic
final class QueryDirectorySource {
    final Path directory
    final Map<String, String> queries
    final Map<String, String> sourceCode

    private QueryDirectorySource(Path directory, Map<String, String> queries, Map<String, String> sourceCode) {
        this.directory = directory
        this.queries = Collections.unmodifiableMap(new LinkedHashMap<>(queries))
        this.sourceCode = Collections.unmodifiableMap(new LinkedHashMap<>(sourceCode))
    }

    static QueryDirectorySource load(Object configuredPath, SQLDatabaseDomain dialect) {
        if (!configuredPath?.toString()?.trim()) throw new IllegalArgumentException('Query source requires a path setting')
        Path root = Path.of(configuredPath.toString()).toAbsolutePath().normalize()
        if (!Files.isDirectory(root) || !Files.isReadable(root)) throw new IllegalArgumentException("Query source directory is not readable: ${root}")

        Map<String, String> queries = new LinkedHashMap<>()
        Map<String, String> sourceCode = new LinkedHashMap<>()
        try (java.util.stream.Stream<Path> paths = Files.walk(root)) {
            List<Path> files = paths.filter { Path path -> Files.isRegularFile(path) }.sorted().toList()
            for (Path file : files) {
                String relative = root.relativize(file).toString().replace('\\', '/')
                if (!relative.toLowerCase(Locale.ROOT).endsWith('.sql')) continue
                Path relativePath = root.relativize(file)
                if (relativePath.nameCount > 2) throw new IllegalArgumentException("Query files may be at the root or one schema directory below it: ${relative}")
                String schema = relativePath.nameCount == 1 ? 'main' : relativePath.getName(0).toString()
                String filename = relativePath.getFileName().toString()
                String table = filename.substring(0, filename.length() - 4)
                if (!schema.trim() || !table.trim()) throw new IllegalArgumentException("Invalid query file path: ${relative}")
                String sql = Files.readString(file)
                String checked
                try {
                    checked = SQLReadQueryValidator.validate(sql, dialect.lookupQueryUsesSquareBracketIdentifiers())
                } catch (IllegalArgumentException exception) {
                    throw new IllegalArgumentException("Invalid query file '${relative}': ${exception.message}", exception)
                }
                if (containsBindParameter(checked)) throw new IllegalArgumentException("Query file '${relative}' contains a parameter; query source files must not use parameters")
                String key = SQLDatabaseDomain.virtualRelationKey(schema, table)
                if (queries.containsKey(key)) throw new IllegalArgumentException("Duplicate query relation '${key}'")
                queries[key] = checked
                sourceCode[key] = sql.trim()
            }
        } catch (IOException exception) {
            throw new IllegalArgumentException("Unable to read query source directory '${root}': ${exception.message}", exception)
        }
        if (queries.isEmpty()) throw new IllegalArgumentException("Query source directory contains no .sql files: ${root}")
        new QueryDirectorySource(root, queries, sourceCode)
    }

    List<Map<String, Object>> schemaRows(String catalogName) {
        Set<String> names = new TreeSet<>()
        for (String key : queries.keySet()) names.add(key.substring(0, key.indexOf('\u0000')))
        List<Map<String, Object>> rows = []
        for (String schema : names) rows.add([schema_name: schema, comment: null, table_catalog: catalogName,
                                              catalog_name: catalogName] as Map<String, Object>)
        rows
    }

    List<Map<String, Object>> tableRows(String catalogName, List<String> includeLike, List<String> excludeLike) {
        List<Map<String, Object>> rows = []
        for (String key : new TreeSet<String>(queries.keySet())) {
            String schema = key.substring(0, key.indexOf('\u0000'))
            String table = key.substring(key.indexOf('\u0000') + 1)
            boolean included = includeLike == null || includeLike.isEmpty()
            if (!included) for (String part : includeLike) if (table.toLowerCase(Locale.ROOT).contains(part.toLowerCase(Locale.ROOT))) included = true
            boolean excluded = false
            if (excludeLike != null) for (String part : excludeLike) if (table.toLowerCase(Locale.ROOT).contains(part.toLowerCase(Locale.ROOT))) excluded = true
            if (included && !excluded) {
                rows.add([table_catalog: catalogName, table_schema: schema, table_name: table,
                          table_type: 'QUERY', comment: null, source_code: sourceCode[key]] as Map<String, Object>)
            }
        }
        rows
    }

    List<Map<String, Object>> columnRows(Connection connection, SQLDatabaseDomain dialect, String catalogName,
                                         List<Map<String, Object>> tableRows) {
        List<Map<String, Object>> rows = []
        for (Map<String, Object> table : tableRows) {
            String schema = table.table_schema.toString()
            String name = table.table_name.toString()
            String sql = queries[SQLDatabaseDomain.virtualRelationKey(schema, name)]
            PreparedStatement statement = null
            ResultSet results = null
            try {
                ResultSetMetaData metadata = null
                if (dialect.supportsPreparedQueryMetadata()) try {
                    statement = connection.prepareStatement(sql)
                    metadata = statement.metaData
                } catch (SQLException ignored) {
                    // Some JDBC drivers cannot prepare a query without executing it; use their
                    // execution path as the dialect fallback below.
                    statement?.close()
                    statement = null
                }
                if (metadata == null) {
                    if (statement == null) statement = connection.prepareStatement(sql)
                    statement.setMaxRows(1)
                    results = statement.executeQuery()
                    metadata = results.metaData
                    // Some drivers initialise result metadata only after the cursor starts.
                    results.next()
                }
                if (metadata == null) throw new IllegalArgumentException("JDBC driver returned no result metadata for query '${schema}.${name}'")
                Set<String> columnLabels = new HashSet<>()
                for (int index = 1; index <= metadata.columnCount; index++) {
                    String label = metadata.getColumnLabel(index)
                    if (!label?.trim()) label = metadata.getColumnName(index)
                    if (!label?.trim()) throw new IllegalArgumentException("Query '${schema}.${name}' has an output column without a name; add a column alias")
                    if (!columnLabels.add(label.toLowerCase(Locale.ROOT))) {
                        throw new IllegalArgumentException("Query '${schema}.${name}' has duplicate output column label '${label}'; use unique aliases")
                    }
                    String typeName = metadata.getColumnTypeName(index)
                    if (!typeName?.trim()) typeName = 'JDBC_TYPE_' + metadata.getColumnType(index)
                    int nullable = metadata.isNullable(index)
                    rows << [table_catalog: catalogName, table_schema: schema, table_name: name,
                             column_name: label, underlying_data_type: typeName,
                             data_type: typeName, data_length: metadata.getPrecision(index),
                             data_precision: metadata.getPrecision(index), data_scale: metadata.getScale(index),
                             is_nullable: nullable != ResultSetMetaData.columnNoNulls,
                             ordinal_position: index.toString(), comment: null]
                }
            } finally {
                results?.close()
                statement?.close()
            }
        }
        rows
    }

    private static boolean containsBindParameter(String sql) {
        int index = 0
        char quote = (char) 0
        while (index < sql.length()) {
            char current = sql.charAt(index)
            if (quote != (char) 0) {
                if (current == quote) {
                    if (index + 1 < sql.length() && sql.charAt(index + 1) == quote) index++
                    else quote = (char) 0
                }
                index++
                continue
            }
            if (current == '\'' || current == '"' || current == '`' || current == '[') {
                quote = current == '[' ? ']' as char : current
                index++
                continue
            }
            if (current == '-' && index + 1 < sql.length() && sql.charAt(index + 1) == '-') {
                index += 2
                while (index < sql.length() && sql.charAt(index) != '\n') index++
                continue
            }
            if (current == '/' && index + 1 < sql.length() && sql.charAt(index + 1) == '*') {
                int end = sql.indexOf('*/', index + 2)
                if (end < 0) return false // malformed comments are rejected by the SQL parser
                index = end + 2
                continue
            }
            if (current == '?' || current == '$' && index + 1 < sql.length() && Character.isDigit(sql.charAt(index + 1))) return true
            if (current == ':' && index + 1 < sql.length() && Character.isJavaIdentifierStart(sql.charAt(index + 1)) &&
                (index == 0 || sql.charAt(index - 1) != ':')) return true
            if (current == '@' && index + 1 < sql.length() && sql.charAt(index + 1) != '@' &&
                Character.isJavaIdentifierStart(sql.charAt(index + 1)) && (index == 0 || sql.charAt(index - 1) != '@')) return true
            index++
        }
        false
    }
}
