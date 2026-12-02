package org.maurodata.plugin.sql.database.cli

import org.maurodata.plugin.sql.database.SQLDatabaseImportObserver

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList

/** Thread-safe run report shared by CLI orchestration and the parallel SQL importer. */
class SQLRunSummary implements SQLDatabaseImportObserver {
    String source
    String outputPath
    int modelsCatalogued
    int tablesCatalogued
    int classesCatalogued
    int columnsCatalogued
    boolean catalogueWritten
    String error
    final List<String> warnings = new CopyOnWriteArrayList<>()
    private final Map<String, Map<String, Object>> lookupDetails = new ConcurrentHashMap<>()

    @Override
    void registerEnumerationLookup(String identifier, String table, boolean enabled) {
        if (!identifier) return
        lookupDetails.compute(identifier) { String ignored, Map<String, Object> old ->
            Map<String, Object> entry = old ?: [identifier: identifier, table: table ?: '(not specified)', enabled: enabled,
                attempted: false, used: false, codesChecked: 0L, codesMatched: 0L, codesUnmatched: 0L,
                operationFailures: 0, errors: new CopyOnWriteArrayList<String>()]
            entry.table = table ?: entry.table
            entry.enabled = enabled
            entry
        }
    }

    @Override
    void attemptEnumerationLookup(String identifier) {
        Map<String, Object> entry = lookupDetails[identifier]
        if (entry != null) synchronized (entry) { entry.attempted = true }
    }

    @Override
    void recordEnumerationLookup(String identifier, long checked, long matched) {
        Map<String, Object> entry = lookupDetails[identifier]
        if (entry == null) return
        synchronized (entry) {
            entry.attempted = true
            entry.used = true
            entry.codesChecked = (entry.codesChecked as long) + checked
            entry.codesMatched = (entry.codesMatched as long) + matched
            entry.codesUnmatched = (entry.codesUnmatched as long) + Math.max(0L, checked - matched)
        }
        if (checked > matched) {
            String warning = "Enumeration lookup '${entry.table}' did not resolve ${checked - matched} distinct source code(s) for ${identifier}."
            if (!warnings.contains(warning)) warnings.add(warning)
        }
    }

    @Override
    void failEnumerationLookup(String identifier, String message) {
        Map<String, Object> entry = lookupDetails[identifier]
        if (entry == null) return
        synchronized (entry) {
            entry.attempted = true
            ((List<String>)entry.errors).add(message)
            entry.operationFailures = (entry.operationFailures as int) + 1
        }
        if (message && !warnings.contains(message)) warnings.add(message)
    }

    boolean lookupTableConfigured() { !lookupDetails.isEmpty() }
    boolean lookupAttempted() { lookupDetails.values().any { it.attempted } }
    boolean lookupUsed() { lookupDetails.values().any { it.used } }
    long codesChecked() { lookupDetails.values().sum { it.codesChecked as long } as long ?: 0L }
    long codesMatched() { lookupDetails.values().sum { it.codesMatched as long } as long ?: 0L }
    long codesUnmatched() { lookupDetails.values().sum { it.codesUnmatched as long } as long ?: 0L }
    int lookupFailures() { lookupDetails.values().sum { it.operationFailures as int } as int ?: 0 }
    List<Map<String, Object>> getEnumerationLookupDetails() { lookupDetails.values().toList().sort { it.identifier as String } }

    String status() {
        if (error) return 'FAILED'
        if (!catalogueWritten && tablesCatalogued == 0) return 'EMPTY (no catalogue written)'
        if (warnings) return 'COMPLETED WITH WARNINGS'
        if (!catalogueWritten) return 'SUCCESS (no catalogue written)'
        'SUCCESS'
    }
}
