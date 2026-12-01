package org.maurodata.plugin.sql.database.cli

import picocli.CommandLine
import org.maurodata.plugin.sql.database.databricks.DatabricksCommand
import org.maurodata.plugin.sql.database.oracle.OracleCommand
import spock.lang.Specification

class SQLServerCommandSpec extends Specification {

    def 'CLI help exposes the vendor-targeted YAML policy option'() {
        given:
        StringWriter output = new StringWriter()

        when:
        new CommandLine(new SQLServerCommand()).usage(new PrintWriter(output))

        then:
        output.toString().contains('--yaml-config')
        output.toString().contains('Vendor-targeted YAML import policy file')
    }

    def 'SQL Server CLI exposes and forwards the datasource authentication and connection options'() {
        given:
        SQLServerCommand command = new SQLServerCommand()
        CommandLine commandLine = new CommandLine(command)
        StringWriter help = new StringWriter()
        commandLine.usage(new PrintWriter(help))

        when:
        commandLine.parseArgs('-d', 'metadata_simple', '-o', 'sqlserver-test-output.json',
            '--authentication-scheme', 'ntlm', '--integrated-security', '--ssl', '--domain', 'EXAMPLE',
            '--server-instance', 'SQLEXPRESS', '--include-views')

        then:
        help.toString().contains('--authentication-scheme')
        help.toString().contains('--integrated-security')
        help.toString().contains('--ssl')
        help.toString().contains('--domain')
        help.toString().contains('--server-instance')
        help.toString().contains('--[no-]include-views')
        command.databaseNames == ['metadata_simple']
        command.authenticationScheme == 'ntlm'
        command.integratedSecurity == true
        command.databaseSSL == true
        command.domain == 'EXAMPLE'
        command.serverInstance == 'SQLEXPRESS'
        command.includeViews

        when:
        SQLServerCommand excludedViewsCommand = new SQLServerCommand()
        new CommandLine(excludedViewsCommand).parseArgs('-d', 'metadata_simple', '-o', 'sqlserver-test-output.json', '--no-include-views')

        then:
        !excludedViewsCommand.includeViews
    }

    def 'all SQL dialect CLIs expose the shared run options'() {
        expect:
        [new SQLServerCommand(), new OracleCommand(), new DatabricksCommand()].every { command ->
            StringWriter output = new StringWriter()
            new CommandLine(command).usage(new PrintWriter(output))
            output.toString().contains('--log-file') &&
                output.toString().contains('--quiet') &&
                output.toString().contains('--summary')
        }
    }

    def 'standalone root help lists every available dialect command'() {
        given:
        StringWriter output = new StringWriter()

        when:
        new CommandLine(new SQLDatabaseCommand()).usage(new PrintWriter(output))

        then:
        output.toString().contains('Usage: mauro-plugin-sql-database')
        output.toString().contains('sqlserver')
        output.toString().contains('oracle')
        output.toString().contains('databricks')
    }

    def 'standalone root dispatches help to each dialect without connecting'() {
        expect:
        ['sqlserver', 'oracle', 'databricks'].every { String dialect ->
            StringWriter output = new StringWriter()
            CommandLine commandLine = new CommandLine(new SQLDatabaseCommand())
            commandLine.setOut(new PrintWriter(output))
            int exitCode = commandLine.execute(dialect, '--help')
            exitCode == 0 && output.toString().contains('--summary')
        }
    }

    def 'dialect synopses list required options before optional options'() {
        expect:
        [
            [new SQLServerCommand(), ['-d', '-o']],
            [new OracleCommand(), ['-d', '-o']],
            [new DatabricksCommand(), ['-c', '-u', '-t', '-o']]
        ].every { List entry ->
            StringWriter output = new StringWriter()
            new CommandLine(entry[0]).usage(new PrintWriter(output))
            String usage = output.toString()
            List<String> lines = usage.readLines()
            int usageLine = lines.findIndexOf { String line -> line.startsWith('Usage:') }
            int synopsisEnd = usageLine + 1
            while (synopsisEnd < lines.size() && (lines[synopsisEnd].startsWith(' ') || !lines[synopsisEnd].trim())) {
                synopsisEnd++
            }
            String synopsis = lines.subList(usageLine, synopsisEnd).join(' ')
            List<Integer> requiredOptionPositions = ((List<String>) entry[1]).collect { String option -> synopsis.indexOf(option) }
            requiredOptionPositions.every { Integer position -> position >= 0 } &&
                requiredOptionPositions == requiredOptionPositions.toSorted() &&
                requiredOptionPositions.last() < synopsis.indexOf('--catalog-as-datamodel')
        }
    }

    def 'standalone SQL Server command rejects missing database and output options before running'() {
        given:
        StringWriter error = new StringWriter()
        StringWriter output = new StringWriter()
        CommandLine commandLine = new CommandLine(new SQLDatabaseCommand())
        commandLine.setErr(new PrintWriter(error))
        commandLine.setOut(new PrintWriter(output))

        when:
        int exitCode = commandLine.execute('sqlserver')

        then:
        exitCode == 2
        error.toString().contains('Missing required options')
        error.toString().contains('--database')
        error.toString().contains('--output')
        !output.toString().contains('Importing database metadata')
    }

    def 'standalone Oracle and Databricks commands reject missing required inputs'() {
        expect:
        ['oracle', 'databricks'].every { String dialect ->
            StringWriter error = new StringWriter()
            CommandLine commandLine = new CommandLine(new SQLDatabaseCommand())
            commandLine.setErr(new PrintWriter(error))
            commandLine.execute(dialect) == 2 && error.toString().contains('Missing required options')
        }
    }
}
