# mauro-plugin-sql-database

Available as a plugin for mauro-micronaut and also as a CLI tool.

## CLI usage

The CLI has one root command with a generic named-source command and direct
vendor commands:

```text
$ java -jar mauro-plugin-sql-database-cli-0.0.2-SNAPSHOT-standalone.jar --help
Usage: mauro-plugin-sql-database [-hV] [COMMAND]
Catalogue metadata from supported data sources.
Use catalogue with named typed connections, or choose a vendor-specific command.
  -h, --help      Show this help message and exit.
  -V, --version   Print version information and exit.
Commands:
  catalogue       Catalogue a named source defined in connections YAML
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
java -jar mauro-plugin-sql-database-cli-0.0.2-SNAPSHOT-standalone.jar databricks --host adb-123.azuredatabricks.net --http-path /sql/1.0/warehouses/abc --token "$DATABRICKS_ACCESS_TOKEN" --catalog main -o databricks.json --summary
```

Use `--help` at the root to list the available commands and `<command> --help` for dialect-specific options. The longer command names shown in the help output remain available as aliases.

Database/catalog and output options are required for each import:

- SQL Server and Oracle require `--database` and `--output`. Username and password are optional because the selected authentication method may obtain credentials elsewhere. Host defaults to `localhost`; port defaults to `1433` for SQL Server and `1521` for Oracle.
- Databricks requires `--catalog`, `--host`, `--http-path`, `--token`, and `--output`. The connection URL is constructed from validated fields; the token can also come from `DATABRICKS_ACCESS_TOKEN`.

The database account must have the permissions appropriate for the intended import.
Lookup SQL is vendor-specific and must be one parsed `SELECT` or `WITH` query.

### Named source connections

Use `catalogue` to select a source and optional lookup source from a connections
YAML file. Connection definitions are separate from the vendor-targeted import
policy YAML passed through `--yaml-config`. Settings are typed and validated;
arbitrary JDBC URLs and property maps are not accepted. Secrets may be written
literally in YAML or referenced as `${env:VARIABLE_NAME}`.

```yaml
connections:
  caboodle:
    type: sqlserver
    settings:
      host: localhost
      port: 1433
      database: Caboodle
      username: metadata_simple
      password: "${env:CABOODLE_PASSWORD}"
  reference:
    type: sqlserver
    settings:
      host: localhost
      port: 1433
      database: ReferenceData
      username: metadata_simple
      password: "${env:CABOODLE_PASSWORD}"
```

```shell
java -jar mauro-plugin-sql-database-cli-0.0.2-SNAPSHOT-standalone.jar catalogue \
  --connections connections.yaml --source caboodle --enum-lookup-source reference \
  --output catalogue.json --summary
```

Lookup relations are searched in `--enum-lookup-source` first and then in the
catalogued source. When a relation is found, errors reading it are reported
directly; fallback occurs only when the relation is absent. Without
`--enum-lookup-source`, the catalogued source is searched. A lookup `SELECT` or
`WITH` query runs against the configured lookup source when present, otherwise
against the catalogued source. Use the following typed settings:

- `sqlserver`: `host`, `port`, `database`, optional `username`, `password`, `domain`, `authenticationScheme`, `integratedSecurity`, `ssl`, and `serverInstance`.
- `oracle`: `host`, `port`, `service`, optional `username` and `password`.
- `databricks`: `host`, `port`, `catalog`, `defaultSchema`, `httpPath`, `ssl`, and `accessToken`.
- `duckdb-csv`: `path`, optional `catalog`, `firstRowIsHeader`, `detectTypes`, and `headers`.

Databricks connection URLs are constructed from validated fields. SQL Server,
Oracle, and Databricks connections do not accept arbitrary JDBC URLs or property
maps. The `duckdb-csv` source type loads CSV, TSV, PSV, and TAB files from a
directory using root files as the `main` schema and immediate child directories
as schemas; nested directory levels beyond that are rejected rather than skipped.
A ZIP archive or a single data file can also be used. The connection settings
`firstRowIsHeader`, `detectTypes`, and `headers` control CSV parsing.
It uses the same catalogue and lookup harness as relational connections.

```yaml
connections:
  caboodle-files:
    type: duckdb-csv
    settings:
      path: ./caboodle-csv
  shared-reference:
    type: duckdb-csv
    settings:
      path: ./reference-csv
```

Views are excluded by default for resource safety. Use `--include-views` to
catalogue views or `--no-include-views` to exclude them explicitly. The existing
table name inclusion and exclusion options also apply to views. Enabling views
can cause the importer to read from them for access checks and summary metadata;
use name filters to limit which views are included.

`--output-model-structure DATA_MODEL` is the default. Use
`--output-model-structure VERSIONED_FOLDER` to put every returned DataModel under
one VersionedFolder in the output JSON. This does not change
`--catalog-as-datamodel`; if the import returns no DataModels, no folder is
written.

Use repeatable `--enum-lookup-rule` options to configure lookup mappings from
the command line. Selectors are case-insensitive regular expressions matched
against complete source schema, table, and column names. The column selector is
required; schema and table selectors may be omitted. Later matching CLI rules
override earlier ones, while matching YAML settings override CLI settings.
Use `\;` to include a literal semicolon inside a selector regex.
Lookup definitions may name a `schema.table` or provide a vendor-specific
`SELECT`/`WITH` query exposing the configured display and value columns.

```powershell
java -jar mauro-plugin-sql-database-cli-0.0.2-SNAPSHOT-standalone.jar sqlserver `
  --enum-lookup-rule 'schema=CLINICAL;table=PERSON;column=STATUS_CODE=>label,code,reference.status' `
  -d metadata_simple -o catalogue.json
```

In Command Prompt (`cmd.exe`), use double quotes around the complete rule:

```cmd
java -jar mauro-plugin-sql-database-cli-0.0.2-SNAPSHOT-standalone.jar sqlserver --enum-lookup-rule "schema=CLINICAL;table=PERSON;column=STATUS_CODE=>label,code,reference.status" -d metadata_simple -o catalogue.json
```

Runs log the selected database/catalog and connection host. Credentials are not included in that connection message.

All dialect commands support the same run controls:

- `--keep-min-max-values` retains exact `min_value` and `max_value` column metadata. By default these potentially sensitive values are removed just before JSON export; the importer still uses them internally for histogram generation.
- `--no-generate-summary-metadata` skips enumeration and date/numeric histogram queries and SummaryMetadata facets. It still creates `entropy`, `imbalance`, and `suggestionIndex` quality metadata.
- `--temp <directory>` selects the workspace for temporary and transitional files. The directory is created if needed and the tool removes its per-run workspace afterwards. It currently applies to DuckDB-backed CSV sources.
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
