# Catalogue extracted CSV files

## In a nutshell

If somebody has already prepared an extract as CSV files, this recipe shows
how to describe those files in place. The directory layout gives the
catalogue a little structure, and DuckDB reads the files locally while the
same shared cataloguing workflow produces the Mauro-format output.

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
and TAB files are supported. Make sure the first row, delimiter, and headers
in your files match the settings you give the tool.

## Point a named connection at the files

Create `connections.yaml`:

```yaml
connections:
  extract:
    type: csv
    settings:
      path: ./research-extract
      firstRowIsHeader: true
      detectTypes: true
```

Paths are read by the process running the JAR. If you run the command from a
different working directory, adjust the path accordingly.

## Check and catalogue

For a CSV connection, the connection check confirms that the path exists and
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
    type: csv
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
