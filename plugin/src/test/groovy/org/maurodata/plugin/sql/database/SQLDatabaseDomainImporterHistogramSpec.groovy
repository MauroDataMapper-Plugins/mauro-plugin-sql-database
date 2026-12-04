package org.maurodata.plugin.sql.database

import org.maurodata.plugin.sql.database.duckdb.DuckDBFileSQLDatabaseDomain
import spock.lang.Specification

class SQLDatabaseDomainImporterHistogramSpec extends Specification {

    def 'integer bins follow the range scale and keep the histogram within ten ranges'() {
        expect: 'a modest two-digit range uses ten-wide buckets'
        SQLDatabaseDomainImporter.makeBinInterval(30L, 10L, 40L) == 10L

        and: 'a three-digit range uses one-hundred-wide buckets'
        SQLDatabaseDomainImporter.makeBinInterval(30L, 100L, 400L) == 100L

        and: 'larger ranges use a small number of wider buckets'
        long interval = SQLDatabaseDomainImporter.makeBinInterval(9000L, 1000L, 10000L)
        interval > 100L
        Math.ceil((10000L - 1000L) / (double) interval) <= 10
    }

    def 'DuckDB date decade and century expressions return integer labels'() {
        given:
        DuckDBFileSQLDatabaseDomain domain = new DuckDBFileSQLDatabaseDomain()

        expect:
        domain.decadeFromDate('event_date').toUpperCase().contains('CAST(')
        domain.centuryFromDate('event_date').toUpperCase().contains('CAST(')
    }
}
