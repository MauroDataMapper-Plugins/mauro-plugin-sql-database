package org.maurodata.plugin.sql.database

import java.sql.Connection

/** Resolves lookup mappings for enumeration codes without binding the lookup database to source SQL. */
interface EnumerationLookupResolver {
    Map<String, String> resolve(Connection sourceConnection, SQLDatabaseDomain sourceDomain,
                                String sourceCatalog, String lookup, String displayColumn,
                                String valueColumn)
}
