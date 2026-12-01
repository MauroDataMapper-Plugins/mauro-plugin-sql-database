package org.maurodata.plugin.sql.database.databricks

import groovy.transform.CompileStatic
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

/** Builds the JDBC URL from validated Databricks connection fields. */
@CompileStatic
final class DatabricksConnectionUrl {
    private DatabricksConnectionUrl() {}

    static String build(String serverHostname, Integer port, String defaultSchema, Boolean ssl, String httpPath) {
        String host = serverHostname?.trim()
        if (!host || !(host ==~ /(?i)[a-z0-9](?:[a-z0-9.-]*[a-z0-9])?/)) {
            throw new IllegalArgumentException('Databricks server hostname must be a hostname without a URL scheme or connection properties')
        }
        if (port == null || port < 1 || port > 65535) {
            throw new IllegalArgumentException('Databricks port must be between 1 and 65535')
        }

        String path = httpPath?.trim()
        if (!path || !path.startsWith('/') || path ==~ /(?s).*([;?\r\n]|#).*|.*\\.*|.*\s.*/) {
            throw new IllegalArgumentException('Databricks HTTP path must be an absolute path without URL or JDBC property delimiters')
        }

        String schema = defaultSchema?.trim()
        if (schema && schema ==~ /(?s).*[;?\/#\r\n].*|.*\\.*/) {
            throw new IllegalArgumentException('Databricks default schema must be one URL path segment')
        }
        String schemaPath = schema ? '/' + URLEncoder.encode(schema, StandardCharsets.UTF_8).replace('+', '%20') : ''
        String sslProperty = ssl == null ? '' : ';SSL=' + (ssl ? '1' : '0')
        'jdbc:databricks://' + host + ':' + port + schemaPath + ';HttpPath=' + path + sslProperty
    }
}
