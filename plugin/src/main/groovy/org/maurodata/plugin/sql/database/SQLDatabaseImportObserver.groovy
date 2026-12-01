package org.maurodata.plugin.sql.database

/** Optional run-event sink used by command-line clients to report enumeration lookup outcomes. */
interface SQLDatabaseImportObserver {
    void registerEnumerationLookup(String identifier, String table, boolean enabled)
    void attemptEnumerationLookup(String identifier)
    void recordEnumerationLookup(String identifier, long checked, long matched)
    void failEnumerationLookup(String identifier, String message)
}
