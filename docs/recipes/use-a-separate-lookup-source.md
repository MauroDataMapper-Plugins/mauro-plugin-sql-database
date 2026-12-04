# Use a separate lookup source

## In a nutshell

If a dataset stores codes while a separate reference source holds their
descriptions, this recipe shows how to bring the two together in the
catalogue. The source data and lookup data can be separate named connections;
the tool uses the lookup to add readable labels to coded values.

## So, the data has codes, and the labels live somewhere else

This is common when terminology tables are maintained separately from
operational data. For example, a Synthea conditions extract has a `Code` and a
`Description`, and OMOP vocabulary data provides a `CONCEPT` table with
`concept_code` and `concept_name`. The Synthea and OHDSI tutorial materials
are useful optional examples, but the steps below work with your own source
and reference files too.

The lookup code must use the same code system and format as the source
column. If a code can appear in more than one vocabulary, filter the lookup
query to the one you mean. If the query returns several labels for one code,
the catalogue may not show the description you expect, so aim for one row per
code.

## Give each location a name

Suppose you have arranged your own files like this:

```text
data/
  conditions/
    conditions.csv
  vocabulary/
    reference/
      CONCEPT.csv
```

The `reference` folder becomes a schema, so the lookup relation is
`reference.CONCEPT`. Define both locations in `connections.yaml`:

```yaml
connections:
  conditions:
    type: file
    settings:
      path: ./data/conditions
  vocabulary:
    type: file
    settings:
      path: ./data/vocabulary
```

Both relative `path` values are resolved from the directory containing
`connections.yaml`. You can keep that file beside the `data` directory and run
the JAR from another working directory without changing these source paths.

The same arrangement works with a database connection for `vocabulary`; the
lookup SQL must then use that database's dialect and actual schema/table names.

## Say which column uses the lookup

Create a file-source policy file, for example `import-policy.yaml`:

```yaml
'.*':
  conditions:
    code:
      enumeration: true
      enumLookupEnabled: true
      enumLookupTable: >-
        SELECT concept_name, concept_code
        FROM reference.CONCEPT
        WHERE vocabulary_id = 'SNOMED'
          AND invalid_reason IS NULL
      enumDisplayColumn: concept_name
      enumCodeColumn: concept_code
```

This rule matches the `code` column in the `conditions` table, regardless of
letter case. The SQL filters to valid SNOMED concepts; adjust the filter to
match your data and your licensed vocabulary. The query must be one read-only
`SELECT` or `WITH` statement. In this example it is DuckDB SQL because both
connections are file sources (file querying is backed by DuckDB).

For a different source table, schema or code column, change the regular
expression rule. Policies are separate from connection settings, so the same
connection file can be used with different import choices.

## Run with the lookup source selected

```shell
java -jar /path/to/mauro-plugin-sql-database-cli-standalone.jar catalogue \
  --connections connections.yaml \
  --source conditions \
  --enum-lookup-source vocabulary \
  --yaml-config import-policy.yaml \
  --output conditions-catalogue.json \
  --summary
```

The lookup source is checked first. If the lookup is found there but cannot
be read, the tool reports the error rather than silently switching to the
catalogued data. If you omit `--enum-lookup-source`, it searches the
catalogued source instead.

If a source code has no matching lookup row, the code itself remains in the
catalogue. Use `--summary` to see how many values matched; that is a useful
first check that the vocabulary filter and code system line up with your data.

### Finding example data

Synthea's site offers a small synthetic CSV sample, including a 100-record
download. The OHDSI `Tutorial-ETL` project describes a Synthea-to-OMOP example
and includes `syntheaRaw` and `vocabulary` data directories. These are optional
ways to explore the shape of source and lookup data without using this tool's
repository. Check the terms for each vocabulary before using or redistributing
it; terminology licenses can differ.

- [Synthea sample downloads](https://synthetichealth.github.io/downloads.html)
- [OHDSI Tutorial-ETL data and setup](https://github.com/OHDSI/Tutorial-ETL#readme)
- [OHDSI vocabulary downloads](https://github.com/OHDSI/Athena/wiki/Download-Vocabularies)
