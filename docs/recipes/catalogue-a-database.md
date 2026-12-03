# Catalogue a relational database

## In a nutshell

If your data is already in a relational database and you want a description of
what is there, this recipe takes you from a named connection to a Mauro-format
catalogue file. It starts with a connection check, then runs the catalogue
using the standalone JAR and a small YAML file.

## So, you have a database you want to describe

You do not need to move the data or build this tool from source. You need the
standalone CLI JAR, Java 17, a connection that the tool can reach, and an
account allowed to read the metadata and data needed for the catalogue.

The connection details live in a YAML file. For example, here is an SQL Server
connection; Oracle and Databricks use the same named-connection shape with
their own typed settings (the [README connection reference](../../README.md#named-source-connections)
lists them).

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
```

The name `warehouse` is just a label used in this configuration. You can call it something
that makes sense to your team. Keeping a password in an environment variable
means it does not need to be written into the YAML, but the tool also accepts
a literal password if that is how your environment is managed.

## First, see whether the connection is ready

Run the connection check before cataloguing:

```shell
java -jar /path/to/mauro-plugin-sql-database-cli-standalone.jar \
  test-connection --connections connections.yaml --connection warehouse
```

This checks that the YAML can be read, that `warehouse` is defined, and that
the database can be reached. It opens and closes a connection without running
catalogue SQL. If it cannot connect, check the host and port, database name,
network route, and the authentication settings expected by your database.
SQL Server integrated or Windows authentication can need additional settings
and, on Windows, the driver's native authentication library; see the
[connection reference](../../README.md#named-source-connections).

## Now make the catalogue

```shell
java -jar /path/to/mauro-plugin-sql-database-cli-standalone.jar catalogue \
  --connections connections.yaml \
  --source warehouse \
  --output warehouse-catalogue.json \
  --summary
```

The command uses the named connection to discover objects and their columns,
then writes a Mauro-format JSON file. `--summary` prints a compact account of
what was catalogued. The tool does not copy rows into an extract or grant
anyone access to the database.

## A few choices you might make next

Views are left out by default because reading a view can be expensive. If you
have selected a small, understood set of views, you can include them and limit
the names in the same run:

```shell
java -jar /path/to/mauro-plugin-sql-database-cli-standalone.jar catalogue \
  --connections connections.yaml --source warehouse \
  --include-views --included-tables diagnosis \
  --output diagnosis-catalogue.json
```

The include/exclude name options match table names and view names. The tool
also builds column distributions and other summary information by default.
If those extra queries are not suitable for this source, add
`--no-generate-summary-metadata`.

If you want to describe only certain schemas or tables, see the options under
`catalogue --help`. For a curated menu based on SQL you choose, continue to
[Make a menu from curated queries](catalogue-curated-queries.md).
