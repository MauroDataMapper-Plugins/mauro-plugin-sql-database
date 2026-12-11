# mauro-plugin-sql-database

**A shared cataloguing capability for information held in data environments.**

Data teams work with information held across many systems and formats. This
project helps them create consistent descriptions of the data available in
those environments, so people can understand what exists before deciding what
they may want to request.

The cataloguer is used by the people who manage data, not directly by
researchers. Its Mauro-format output is processed by a companion tool, being
developed alongside this one, into a user interface for browsing descriptions.
Researchers can use that interface to consider what may be relevant and follow
the environment's established process to request an extract. The same approach
can be used to describe extracts once they are available, helping people
understand what an extract contains and where it came from.

The cataloguer describes data in place; it does not deliver extracts or make
access decisions. Those remain with the relevant environment and its existing
governance processes.

## Why Mauro format

Mauro provides a carefully structured way to describe data, with accompanying
tools and user interfaces for maintaining, linking and browsing those
descriptions. Using Mauro format gives the cataloguer an established way to
represent information about data and connect it with the wider catalogue
experience, rather than creating a format that would need its own ecosystem.
See the [Mauro Data Mapper introduction](https://maurodatamapper.github.io/about/introduction/)
for more about its approach.

## Examples of catalogue views

These examples show how descriptions can help people explore the contents of a
dataset and understand how related information connects.

### Exploring field summaries

The graphs show example distributions for date fields, giving a quick view of
how values are spread across years or decades.

![Example distribution of activation dates by year](./Activationdate.png)

![Example distribution of condition era end dates by decade](./Condition_Era_End_Date.png)

![Example distribution of dates of birth by year](./DOB.png)

### Following relationships between data descriptions

This dataflow illustrates how related descriptions can be connected and
followed across source and target datasets.

![Dataflow connecting related fields across source and target data descriptions](./dataflow.png)

## Built around current practice

Data managers, engineers and analysts already work across a range of systems
and file formats. SQL Server, Oracle, Databricks, CSV and Parquet are examples
supported today; the focus is a consistent cataloguing process that can
accommodate the technologies teams use and evolve as those environments change.

Recent work has brought these source types under one shared workflow. Common
cataloguing behaviour is handled consistently while each source provides the
connection and discovery details it needs. This creates a foundation for
describing both source datasets and extracts using the same approach.

Organisations use data in different ways and have different platforms,
policies and priorities. The tool is intended to serve that range: from
cataloguing a warehouse for broad discovery, to describing a curated dataset
or an extract for a particular research workflow. Teams can select multiple
sources, choose which data objects to include, decide whether views and
detailed summaries are appropriate, and configure how coded values and
important identifiers are described. These settings help fit the catalogue to
its purpose, local requirements and the workload a source can support. The
shared approach can also evolve as organisations' needs and technologies change.

## For technical users

This repository provides the source adapters and the command-line tool used
to create catalogue output. It is also available as a plugin for
[`mauro-micronaut`](https://github.com/MauroDataMapper/mauro-micronaut).

The tool reads from configured sources and produces descriptions rather than
extract files. Some generated metadata, such as counts, histograms and lookup
values, is derived from source data; operators should configure and review it
according to the policies of their environment.

### Walk-throughs and recipes

Choose the walk-through closest to the job in front of you. Each one uses
example names and paths that you can replace with your own data and connection
details; none requires a checkout of this repository or another plugin
repository. You need the standalone CLI JAR and Java 17+.

- [Catalogue a relational database](docs/recipes/catalogue-a-database.md) —
  define a named connection, check it, and create a first catalogue.
- [Catalogue tabular files](docs/recipes/catalogue-tabular-files.md) —
  describe tabular (CSV, Parquet) files that are already on disk, including a directory layout.
- [Make a menu from curated queries](docs/recipes/catalogue-curated-queries.md) —
  treat selected read-only SQL queries as virtual tables for a catalogue run.
- [Use a separate lookup source](docs/recipes/use-a-separate-lookup-source.md) —
  match coded values to descriptions held in another source.
- [Check a connection before cataloguing](docs/recipes/test-a-connection.md) —
  use the connection check to catch configuration and reachability problems.

### Query data-flow examples

These diagrams use synthetic clinical fixtures to show how the query analyzer
traces redacted source fields, shared patient-ID mappings and reference lookups
into menu relations. They contain no real patient data. Start with the
[table-level overview](docs/data-flow/overview.md), then follow its links to
the column-level view for each query.

## CLI usage

The standalone CLI exposes one cataloguing workflow. Select one or more
database or file sources by name; the connection YAML selects the source adapter.

```text
$ java -jar mauro-plugin-sql-database-cli-0.0.2-SNAPSHOT-standalone.jar --help
Usage: mauro-plugin-sql-database [-hV] [COMMAND]
Catalogue metadata from SQL Server, Oracle, Databricks, file, or query-directory sources.
Use the shared catalogue command with named typed connections.
  -h, --help      Show this help message and exit.
  -V, --version   Print version information and exit.
Commands:
  catalogue  Catalogue one or more named sources defined in connections YAML
  test-connection  Check a named source configuration and reachability
```

Build the standalone JAR with Gradle:

```shell
./gradlew :cli:shadowJar
```

This creates `cli/build/libs/mauro-plugin-sql-database-cli-0.0.2-SNAPSHOT-standalone.jar`. It contains the CLI, database drivers, and runtime dependencies; running it needs Java 17 but does not need Gradle or dependency downloads. A database connection still requires network access to the selected database.

On pushes to `main`, CI publishes the standalone CLI JAR to the Mauro distribution repository, separately from the plugin library published to the snapshot repository.

Use `--help` at the root or after `catalogue` to see the shared options.

Use `test-connection --connections connections.yaml --connection warehouse`
to check the named settings and confirm that a database connection can be
opened and closed without running a catalogue query. For file sources it checks that
the configured source path is readable. For a query source it also validates
all SQL files before checking the backing connection.

The database account must have the permissions appropriate for the intended import.
Lookup SQL is vendor-specific and must be one parsed `SELECT` or `WITH` query.

### Named source connections

Use `catalogue` to select one or more sources and an optional lookup source from
a connections YAML file. Connection definitions are separate from the vendor-targeted import
policy YAML passed through `--yaml-config`. Settings are typed and validated;
arbitrary JDBC URLs and property maps are not accepted. Secrets may be written
literally in YAML or referenced as `${env:VARIABLE_NAME}`.

Relative `path` settings for `file` and `query` connections are resolved from
the directory containing the connections YAML. Absolute paths are not rebased.
The CLI path arguments themselves, including `--connections`, `--output`,
`--log-file`, and `--temp`, are relative to the directory where you run Java.

```yaml
connections:
  warehouse:
    type: sqlserver
    settings:
      host: localhost
      port: 1433
      database: Warehouse
      username: metadata_simple
      password: "${env:WAREHOUSE_PASSWORD}"
  reference:
    type: sqlserver
    settings:
      host: localhost
      port: 1433
      database: ReferenceData
      username: metadata_simple
      password: "${env:REFERENCE_PASSWORD}"
  extracts:
    type: file
    settings:
      path: ./warehouse-files
  diagnosis-queries:
    type: query
    settings:
      path: ./queries
      connection: warehouse
```

```shell
java -jar mauro-plugin-sql-database-cli-0.0.2-SNAPSHOT-standalone.jar catalogue \
  --connections connections.yaml --source warehouse --source extracts \
  --enum-lookup-source reference --output catalogue.json \
  --output-model-structure VERSIONED_FOLDER --summary
```

Repeat `--source` for each named connection. Sources may use different types in
one run. If the import could produce more than one DataModel, specify
`--output-model-structure VERSIONED_FOLDER`; otherwise the command fails before
connecting instead of writing only one model.

Lookup relations are searched in `--enum-lookup-source` first and then in the
catalogued source. When a relation is found, errors reading it are reported
directly; fallback occurs only when the relation is absent. Without
`--enum-lookup-source`, the catalogued source is searched. A lookup `SELECT` or
`WITH` query runs against the configured lookup source when present, otherwise
against the catalogued source. Use the following typed settings:

- `sqlserver`: `host`, `port`, `database`, optional `username`, `password`, `domain`, `authenticationScheme`, `integratedSecurity`, `ssl`, and `serverInstance`.
- `oracle`: `host`, `port`, `service`, optional `username` and `password`.
- `databricks`: `host`, `port`, `catalog`, `defaultSchema`, `httpPath`, `ssl`, and `accessToken`.
- `file`: `path`, optional `catalog`, `firstRowIsHeader`, `detectTypes`, and `headers` for delimited formats.
- `query`: `path` to a directory of SQL files and `connection` naming the database or file connection that executes them.

Databricks connection URLs are constructed from validated fields. SQL Server,
Oracle, and Databricks connections do not accept arbitrary JDBC URLs or property
maps. The `file` source type loads CSV, TSV, PSV, TAB, and Parquet files using
DuckDB. It accepts a directory, ZIP archive, or a single data file. Each file
is one table; root files map to the `main` schema and files in immediate child
directories map to schemas named after those directories. Deeper nested
directory levels are rejected. The settings `firstRowIsHeader`, `detectTypes`,
and `headers` apply to delimited files. Parquet files are read according to
their `.parquet` extension and retain the types recorded in their file schema.
Parquet is a widely used interchange format across data lake and warehouse
tools; it carries tabular schema and type information, though it does not
guarantee preservation of database comments, constraints, or other catalogue
metadata. File sources use the same catalogue and lookup harness as relational
connections. When `catalog` is omitted, the connection name is used.

Query sources use the same harness and are selected with `--source` or
`--enum-lookup-source`. Each `.sql` file is treated as a table for that
catalogue run. Files at the root belong to the `main` schema; files in an
immediate child directory use that directory's name as their schema. Each
query must be one read-only `SELECT` or `WITH` statement and cannot ask for
parameter values.
The tool validates all query files before connecting and asks the database
driver for the output columns (including SQL aliases). The originating SQL is
not included in the catalogue, so the output describes the results without
exposing the query text. If sharing the originating SQL is appropriate, use
`--include-query-source-code` to include it as `source_code` metadata. If a
driver can only describe the output after a query starts, the tool requests at
most one row for that check. The queries act like tables during the run; the
tool does not create database views.

```yaml
connections:
  warehouse-files:
    type: file
    settings:
      path: ./warehouse-files
  shared-reference:
    type: file
    settings:
      path: ./reference-files
```

Views are excluded by default for resource safety. Use `--include-views` to
catalogue views or `--no-include-views` to exclude them explicitly. The existing
table name inclusion and exclusion options also apply to views. Enabling views
can cause the importer to read from them for access checks and summary metadata;
use name filters to limit which views are included.

`--output-model-structure DATA_MODEL` is the default when one DataModel can be
produced. If multiple sources are selected, or schemas may become separate
DataModels, use `--output-model-structure VERSIONED_FOLDER` to put every result
under one VersionedFolder. This does not change `--catalog-as-datamodel`; an
empty import still writes no folder.

Use repeatable `--enum-lookup-rule` options to configure lookup mappings from
the command line. Selectors are case-insensitive regular expressions matched
against complete source schema, table, and column names. The column selector is
required; schema and table selectors may be omitted. Later matching CLI rules
override earlier ones, while matching YAML settings override CLI settings.
Use `\;` to include a literal semicolon inside a selector regex.
Lookup definitions may name a `schema.table` or provide a vendor-specific
`SELECT`/`WITH` query exposing the configured display and value columns.

```powershell
java -jar mauro-plugin-sql-database-cli-0.0.2-SNAPSHOT-standalone.jar catalogue `
  --enum-lookup-rule 'schema=CLINICAL;table=PERSON;column=STATUS_CODE=>label,code,reference.status' `
  --connections connections.yaml --source warehouse -o catalogue.json
```

In Command Prompt (`cmd.exe`), use double quotes around the complete rule:

```cmd
java -jar mauro-plugin-sql-database-cli-0.0.2-SNAPSHOT-standalone.jar catalogue --enum-lookup-rule "schema=CLINICAL;table=PERSON;column=STATUS_CODE=>label,code,reference.status" --connections connections.yaml --source warehouse -o catalogue.json
```

Runs log the selected database/catalog and connection host. Credentials are not included in that connection message.

All catalogue runs support the same run controls:

- `--keep-min-max-values` includes the exact lowest and highest observed values in the catalogue. They are omitted by default because exact values can reveal sensitive information.
- `--no-generate-summary-metadata` skips optional column distributions and summary queries when those are not suitable for the source or catalogue purpose. It still creates the `entropy`, `imbalance`, and `suggestionIndex` quality measures.
- `--temp <directory>` selects the workspace for temporary and transitional files. The directory is created if needed and the tool removes its per-run workspace afterwards. It currently applies to DuckDB-backed file sources.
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
