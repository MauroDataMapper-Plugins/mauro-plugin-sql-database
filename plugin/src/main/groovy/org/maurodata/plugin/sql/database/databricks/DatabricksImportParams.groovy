package org.maurodata.plugin.sql.database.databricks

import org.maurodata.plugin.sql.database.SQLDatabaseDomainImportParams
import org.maurodata.plugin.importer.config.ImportGroupConfig
import org.maurodata.plugin.importer.config.ImportParameterConfig

import groovy.transform.AutoClone

@AutoClone
class DatabricksImportParams extends SQLDatabaseDomainImportParams {

    @ImportParameterConfig(displayName = 'Databricks server hostname', order = 1,
        group = @ImportGroupConfig(name = 'Databricks DataSource Connection Details', order = 1),
        description = ['Hostname of the Databricks compute resource'])
    String serverHostname

    @ImportParameterConfig(displayName = 'Databricks port', order = 2, optional = true,
        group = @ImportGroupConfig(name = 'Databricks DataSource Connection Details', order = 1),
        description = ['Port of the Databricks compute resource; defaults to 443'])
    Integer port = 443

    @ImportParameterConfig(displayName = 'Databricks HTTP path', order = 3,
        group = @ImportGroupConfig(name = 'Databricks DataSource Connection Details', order = 1),
        description = ['HTTP path of the Databricks compute resource'])
    String httpPath

    @ImportParameterConfig(displayName = 'Databricks default schema', order = 4, optional = true,
        group = @ImportGroupConfig(name = 'Databricks DataSource Connection Details', order = 1),
        description = ['Optional default schema path segment for the JDBC connection'])
    String defaultSchema

    @ImportParameterConfig(displayName = 'Use SSL', order = 5, optional = true,
        group = @ImportGroupConfig(name = 'Databricks DataSource Connection Details', order = 1),
        description = ['Override the Databricks JDBC SSL default'])
    Boolean ssl

    @ImportParameterConfig(
        displayName = 'Databricks JDBC access token',
        order = 6,
        group = @ImportGroupConfig(
            name = 'Databricks DataSource Connection Details',
            order = 1
        ),
        description = ['The Databricks personal access token (secret)']
    )
    String accessToken
}
