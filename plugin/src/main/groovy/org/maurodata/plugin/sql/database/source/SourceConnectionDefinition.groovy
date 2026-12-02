package org.maurodata.plugin.sql.database.source

import groovy.transform.CompileStatic

/** A named, typed source connection loaded from the connections YAML file. */
@CompileStatic
class SourceConnectionDefinition {
    final String name
    final String type
    final Map<String, Object> settings

    SourceConnectionDefinition(String name, String type, Map<String, Object> settings) {
        this.name = name
        this.type = type
        this.settings = Collections.unmodifiableMap(new LinkedHashMap<>(settings))
    }
}
