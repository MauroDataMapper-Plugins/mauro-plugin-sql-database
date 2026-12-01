# mauro-plugin-sql-database

Available as a plugin for mauro-micronaut and also as a CLI tool.

## CLI usage

The CLI has one root command with a subcommand for each supported database:

```text
$ java -jar mauro-plugin-sql-database-cli-0.0.2-SNAPSHOT-standalone.jar --help
Usage: mauro-plugin-sql-database [-hV] [COMMAND]
Catalogue metadata from supported relational databases.
Choose a dialect command to see its connection options.
  -h, --help      Show this help message and exit.
  -V, --version   Print version information and exit.
Commands:
  sqlserver, mauro-plugin-database-sqlserver    Extract metadata from SQL Server
  oracle, mauro-plugin-database-oracle          Extract metadata from Oracle
  databricks, mauro-plugin-database-databricks  Extract metadata from Databricks
```

Build the standalone JAR with Gradle:

```shell
./gradlew :cli:shadowJar
```

This creates `cli/build/libs/mauro-plugin-sql-database-cli-0.0.2-SNAPSHOT-standalone.jar`. It contains the CLI, database drivers, and runtime dependencies; running it needs Java 17 but does not need Gradle or dependency downloads. A database connection still requires network access to the selected database.

Run a dialect by naming its subcommand before its options:

```shell
java -jar mauro-plugin-sql-database-cli-0.0.2-SNAPSHOT-standalone.jar sqlserver -d metadata_simple -u sa -p 'password' -o sqlserver.json --summary
java -jar mauro-plugin-sql-database-cli-0.0.2-SNAPSHOT-standalone.jar oracle -d FREEPDB1 -u metadata_simple -p 'password' -o oracle.json --summary
java -jar mauro-plugin-sql-database-cli-0.0.2-SNAPSHOT-standalone.jar databricks --url 'jdbc:databricks://...' --token "$DATABRICKS_ACCESS_TOKEN" --catalog main -o databricks.json --summary
```

Use `--help` at the root to list the available commands and `<command> --help` for dialect-specific options. The longer command names shown in the help output remain available as aliases.

Database/catalog and output options are required for each import:

- SQL Server and Oracle require `--database` and `--output`. Username and password are optional because the selected authentication method may obtain credentials elsewhere. Host defaults to `localhost`; port defaults to `1433` for SQL Server and `1521` for Oracle.
- Databricks requires `--catalog`, `--url`, `--token`, and `--output`. The token can also come from `DATABRICKS_ACCESS_TOKEN`.

Views are excluded by default for resource safety. Use `--include-views` to
catalogue views or `--no-include-views` to exclude them explicitly. The existing
table name inclusion and exclusion options also apply to views. Enabling views
can cause the importer to read from them for access checks and summary metadata;
use name filters to limit which views are included.

Runs log the selected database/catalog and connection host. Credentials are not included in that connection message.

All dialect commands support the same run controls:

- `--log-file <path>` appends run logs to a file.
- `--quiet` suppresses console log messages; file logging remains active.
- `--summary` prints run status and catalogue totals, including when quiet. When enumeration lookups run, it also reports each lookup's table or query, checked and matched codes, and failures.

For test-container setup and database-specific Gradle CLI examples, see the
[SQL Server](docker/sqlserver/README.md) and [Oracle](docker/oracle/README.md)
instructions.

### Vendor-targeted import YAML

Pass `--yaml-config /path/to/sqlserver-import.yaml` to the CLI, or set
`yamlConfigPath` on the importer parameters. Keep one configuration file per
database vendor because lookup tables and SQL expressions can be vendor-specific.
Rules are case-insensitive regular expressions matched against complete schema,
table, and column names. Matching rules are applied in file order; later options
override earlier ones. Use `$` for schema or table defaults.

```yaml
'.*':
  '.*':
    '.*':
      enumerationIfLowCardinalityHeuristic: true
    '.*_(Name|Id|Date)':
      enumerationIfLowCardinalityHeuristic: false
    status_code:
      enumeration: true
      enumLookupTable: reference.status_lookup
      enumDisplayColumn: display_name
      enumCodeColumn: code
      enumLookupEnabled: true
    person_key:
      countIdentifier: true
      countLabel: patient identifier
  audit_.*:
    $:
      exclude: true
```

Supported rules include `exclude`, `enumeration`,
`enumerationIfLowCardinalityHeuristic`, `enumLookupEnabled`,
`enumLookupTable`, `enumDisplayColumn`, `enumCodeColumn`, `countIdentifier`,
and `countLabel`. The first imported column marked `countIdentifier: true` is
used. Its distinct count and configured `countLabel` are emitted as plugin
metadata on the table; ordinary row counts and distinct column counts remain
available. Lookup table identifiers and any lookup SQL must be valid for the
selected vendor. Source comments/descriptions are retained at catalog, schema,
table, and column levels where the database exposes them.
