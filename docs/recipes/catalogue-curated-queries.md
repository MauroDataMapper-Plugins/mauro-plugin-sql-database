# Make a menu from curated queries

## In a nutshell

If cataloguing every table is too broad, or if you want to present a set of
well-understood research topics, you can give the tool a directory of
read-only SQL files. Each file is treated as a virtual table for that run.
The output describes the query results without creating database views or
changing the source database.

## So, you have a few queries people already trust

Put each query in its own `.sql` file. For example:

```text
catalogue-queries/
  diagnoses.sql
  laboratory/
    results.sql
```

The root query becomes `main.diagnoses`; the query in `laboratory/` becomes
`laboratory.results`. A directory directly below the query root names the
schema. Put a useful filename on each query, because that filename becomes
the table name in this run.

Each file must contain exactly one read-only `SELECT` or `WITH` query. The
tool does not ask for query parameter values, so write each query so it can
run on its own. Give every output column a unique name, usually with an alias;
those names become the catalogue's column names.

Here is an illustrative query; replace its table and column names with ones
from your own database:

```sql
SELECT
    d.PatientId AS patient_id,
    d.DiagnosisEventId AS diagnosis_event_id,
    d.DiagnosisDate AS diagnosis_date,
    c.DiagnosisName AS diagnosis_name
FROM DiagnosisFactTable AS d
JOIN DiagnosisDimensionTable AS c
  ON c.DiagnosisId = d.DiagnosisId
```

The SQL dialect must match the database that will run it. The tool asks the
database driver for the query's output columns. Some drivers can only report
those after a query starts; when needed, the tool requests at most one row for
this check. The catalogue may also read the query results again to build
column summaries, so choose queries that suit the expected workload and the
permissions of the connection.

## Connect the query directory to a named source

The query definition points both to the directory and to the named connection
that will execute the SQL:

```yaml
connections:
  warehouse:
    type: sqlserver
    settings:
      host: sql.example.org
      port: 1433
      database: ResearchWarehouse
      username: metadata_reader
      password: "${env:WAREHOUSE_PASSWORD}"
  research-menu:
    type: query
    settings:
      path: ./catalogue-queries
      connection: warehouse
```

The query `path` is relative to the directory containing
`connections.yaml`, not to the directory where you happen to launch Java. That
means the YAML and its query directory can stay together if you move the
catalogue setup elsewhere. The `--connections` argument itself is still
resolved from your current working directory.

The SQL files stay where you put them; the tool does not store them in the
database or create permanent views. For this catalogue run, each query appears
as a table that the tool can discover and describe. The originating SQL is not
included in the catalogue, which helps avoid exposing details of your schema
or query logic in the output. If you have permission to share that detail and
want it included as `source_code` metadata, add `--include-query-source-code`.

## Check the setup, then run it

The connection check validates the files and checks the backing connection. It does
not execute the query files:

```shell
java -jar /path/to/mauro-plugin-sql-database-cli-standalone.jar \
  test-connection --connections connections.yaml --connection research-menu
```

Then catalogue the selected query source:

```shell
java -jar /path/to/mauro-plugin-sql-database-cli-standalone.jar catalogue \
  --connections connections.yaml --source research-menu \
  --output research-menu.json --summary
```

If an SQL file is empty, malformed, contains more than one statement, asks for
parameter values, or tries to change data, the tool reports the file path and
stops before connecting. If a query uses a table or column name that does not
exist in your database, the database reports that when the catalogue run
needs to inspect or read it.

To catalogue tabular files directly, rather than a set of SQL-defined virtual
tables, see [Catalogue tabular files](catalogue-tabular-files.md).
