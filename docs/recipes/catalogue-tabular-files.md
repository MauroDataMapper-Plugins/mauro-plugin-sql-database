# Catalogue tabular files

## In a nutshell

If somebody has already prepared a tabular extract, this recipe shows how to
describe those files in place. The directory layout gives the catalogue a
little structure, and DuckDB reads the files locally while the same shared
cataloguing workflow produces the Mauro-format output.

## So, you have an extract on disk

Imagine an extract directory like this:

```text
research-extract/
  patients.csv
  encounters.csv
  clinical/
    diagnoses.csv
```

Files directly in the directory become tables in the `main` schema. Files in
an immediate child directory become tables in a schema named after that
directory, so `clinical/diagnoses.csv` appears under `clinical`. Deeper
nested folders are not supported as schema levels.

The source can be a directory, one data file, or a ZIP archive. CSV, TSV, PSV,
TAB, and Parquet files are supported. Parquet is a typed columnar interchange
format used by many data lake and warehouse tools. It retains the file's
column names and types, but should not be assumed to carry database comments,
constraints, or all other catalogue metadata. Make sure the first row,
delimiter, and headers in delimited files match the settings you give the tool.

## Point a named connection at the files

Create `connections.yaml`:

```yaml
connections:
  extract:
    type: file
    settings:
      path: ./research-extract
      firstRowIsHeader: true
      detectTypes: true
```

The `path` in the YAML is relative to the directory containing
`connections.yaml`. If that YAML sits beside `research-extract`, then
`./research-extract` points to this folder. Moving the YAML and extract
together keeps the path valid, even if you run the JAR from another working
directory. The path you pass to `--connections` (and paths such as `--output`)
is relative to the directory where you run Java.

## Check and catalogue

For a file connection, the connection check confirms that the path exists and
is readable. It does not scan the files for header or data problems.

```shell
java -jar /path/to/mauro-plugin-sql-database-cli-standalone.jar \
  test-connection --connections connections.yaml --connection extract

java -jar /path/to/mauro-plugin-sql-database-cli-standalone.jar catalogue \
  --connections connections.yaml --source extract \
  --output extract-catalogue.json --summary
```

The catalogue run reads the files to discover columns and calculate the
configured metadata. It can also add distributions and summary information
about column values. If you only want the descriptions and basic quality
indicators, add `--no-generate-summary-metadata` to skip those extra summaries.

## What if the extract arrives as a ZIP?

Point `path` at the archive instead of a directory:

```yaml
connections:
  extract:
    type: file
    settings:
      path: ./research-extract.zip
```

The tool uses a temporary workspace while reading archive contents. Choose a
writable location with `--temp /path/to/workspace` when the default temporary
directory is not suitable. The per-run workspace is removed when the run
finishes.

For a relational source instead of a file extract, see
[Catalogue a relational database](catalogue-a-database.md). To make selected
queries look like tables in the catalogue, see
[Make a menu from curated queries](catalogue-curated-queries.md).
