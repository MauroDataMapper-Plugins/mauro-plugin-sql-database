package org.maurodata.plugin.sql.database.source

import spock.lang.Specification

import java.nio.file.Files

class SourceConnectionsConfigSpec extends Specification {

    def 'loads named typed connections and leaves literal secrets intact'() {
        given:
        def configPath = Files.createTempFile('connections', '.yaml')
        Files.writeString(configPath, '''
connections:
  caboodle:
    type: sqlserver
    settings:
      host: caboodle.example.org
      password: "literal-secret"
''')

        when:
        SourceConnectionsConfig config = SourceConnectionsConfig.load(configPath.toString())

        then:
        config.get('caboodle').type == 'sqlserver'
        config.get('caboodle').settings.host == 'caboodle.example.org'
        config.get('caboodle').settings.password == 'literal-secret'
    }

    def 'resolves an explicit environment variable reference'() {
        given:
        def configPath = Files.createTempFile('connections-env', '.yaml')
        Files.writeString(configPath, '''
connections:
  databricks:
    type: databricks
    settings:
      accessToken: "${env:PATH}"
''')

        expect:
        SourceConnectionsConfig.load(configPath.toString()).get('databricks').settings.accessToken == System.getenv('PATH')
    }

    def 'reports an unset environment variable without printing a secret value'() {
        given:
        def configPath = Files.createTempFile('connections-missing-env', '.yaml')
        Files.writeString(configPath, '''
connections:
  oracle:
    type: oracle
    settings:
      password: "${env:MAURO_TEST_MISSING_CONNECTION_SECRET}"
''')

        when:
        SourceConnectionsConfig.load(configPath.toString())

        then:
        def exception = thrown(IllegalArgumentException)
        exception.message.contains('MAURO_TEST_MISSING_CONNECTION_SECRET')
        !exception.message.contains('password value')
    }

    def 'rejects unrestricted URL and JDBC property pass-through'() {
        when:
        def configPath = Files.createTempFile('connections-raw-url', '.yaml')
        Files.writeString(configPath, '''
connections:
  warehouse:
    type: databricks
    settings:
      url: "jdbc:databricks://host;AuthMech=0"
''')
        SourceConnectionsConfig.load(configPath.toString())

        then:
        def exception = thrown(IllegalArgumentException)
        exception.message.contains('typed connection settings')
    }

    def 'does not echo malformed YAML lines or parser details that might include literal secrets'() {
        given:
        def configPath = Files.createTempFile('connections-malformed', '.yaml')
        String secret = 'literal-secret-that-must-not-be-echoed'
        Files.writeString(configPath, "connections: [\npassword: ${secret}\n")

        when:
        SourceConnectionsConfig.load(configPath.toString())

        then:
        def exception = thrown(IllegalArgumentException)
        !exception.message.contains(secret)
        exception.cause == null
    }
}
