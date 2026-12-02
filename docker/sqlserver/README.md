# Test SQL Server docker container
Run these commands in order. Press the play icon if you are using IntelliJ
# Building
```bash
   docker build -t azure-sql-edge-with-sqlcmd .
```
# Running
```bash
   docker run --rm -it -p 1433:1433 azure-sql-edge-with-sqlcmd
```
If all has gone well, you should see the T-SQL prompt in the terminal.

```text
Data loaded in
Starting T-SQL prompt
1> 
```

Test it has worked with:

```SQL
> USE metadata_simple
> GO

Changed database context to 'metadata_simple'.
> SELECT * FROM organisation
> GO
.....
```

# To run the shared catalogue command

From the repository root, create a named SQL Server connection file:

```bash
cat > connections.local.yaml <<'YAML'
connections:
  local-sqlserver:
    type: sqlserver
    settings:
      host: localhost
      port: 1433
      database: metadata_simple
      username: sa
      password: "YourStrong!Passw0rd"
YAML
./gradlew :cli:run --args='catalogue --connections connections.local.yaml --source local-sqlserver --output sqlserver.json'
```
