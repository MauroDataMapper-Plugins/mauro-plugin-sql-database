# Check a connection before cataloguing

## In a nutshell

If you are setting up the tool for the first time, or a catalogue run cannot
reach its source, `test-connection` is a quick connection check. It checks the
named settings and reachability without doing a catalogue run, so you can catch
straightforward setup problems first.

## So, you have a connection file and want to see if it is ready

The command needs the connections YAML and the name you gave the source:

```shell
java -jar /path/to/mauro-plugin-sql-database-cli-standalone.jar \
  test-connection --connections connections.yaml --connection warehouse
```

For a database, the command checks that the YAML is readable, the named
connection exists, the settings are valid, and it can open a connection. It
then closes that connection. It does not run catalogue queries or execute
your query files.

For a file source it checks that the configured file or directory exists and
is readable. It does not read every file or verify that its header and rows
can be parsed. For a query source it first validates the SQL files, then
checks the backing database or file path. It does not ask the database to
prepare or run each query.

## If it fails, where should you look?

Start with the message from the tool, then check the likely cause:

- **The connections file is not readable:** check its path and filesystem
  permissions.
- **The connection name is missing:** compare `--connection` with the names
  under `connections:` in the YAML.
- **A database cannot be reached:** check host, port, database or service name,
  network routing, and the authentication options for that database.
- **A file path cannot be reached:** check the path from the directory where
  `connections.yaml` is stored (unless it is absolute), and check read
  permissions. The `--connections` argument itself is relative to the
  directory where you run `java`.
- **A query file fails validation:** check the named `.sql` file. It must be
  non-empty and contain one read-only `SELECT` or `WITH` query without bind
  parameters.
- **The temporary workspace is not writable:** choose a writable directory
  with `--temp`.

You can check a temporary workspace at the same time:

```shell
java -jar /path/to/mauro-plugin-sql-database-cli-standalone.jar \
  test-connection --connections connections.yaml --connection extract \
  --temp ./catalogue-temp
```

## What this check cannot tell you

A successful connection check means the configuration can be read and the
source can be reached. It does not prove that the account can read every
table, that a query's table and column names are valid, or that a full
catalogue run will fit your source's performance limits. Those are exercised
by the catalogue run itself. If you are not ready to catalogue everything,
use the schema and table filters or start with a carefully selected query
source.

Once the check succeeds, continue with
[Catalogue a relational database](catalogue-a-database.md),
[Catalogue tabular files](catalogue-tabular-files.md), or
[Make a menu from curated queries](catalogue-curated-queries.md).
