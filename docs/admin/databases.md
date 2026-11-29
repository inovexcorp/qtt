# Databases

QTT stores its configuration in a relational database: datasources, routes and their templates, layers, API keys,
health-check history (7 days) and metrics history (30 minutes). Query results are never stored there.

## Supported databases

| Database | `DB_URL` | Notes |
|---|---|---|
| Apache Derby 10.16 (embedded) | `jdbc:derby:data/database;create=true` (default) | Inside the QTT process. One instance only; evaluation and small test systems |
| PostgreSQL 16+ | `jdbc:postgresql://host:5432/qtt` | Recommended for production |
| Microsoft SQL Server 2019+ | `jdbc:sqlserver://host:1433;databaseName=qtt;encrypt=true` | Add `trustServerCertificate=true` only for test servers |

QTT detects the database type from the `DB_URL` prefix; `QTT_DB_KIND` (`derby`, `postgresql` or `mssql`) overrides
the detection. Set the account with `DB_USER` and `DB_PASSWORD`. The JDBC drivers are bundled. (`DB_DRIVER_NAME` from
1.x is still accepted but no longer needed.)

QTT creates its tables at first start and adds new columns when you upgrade; there are no migration scripts to run.
The account needs rights to create and alter tables in its database
([Least-privilege database account](security.md#least-privilege-database-account)).

## PostgreSQL

```sql
CREATE DATABASE qtt;
CREATE USER qtt WITH PASSWORD 'change-me';
ALTER DATABASE qtt OWNER TO qtt;
```

```bash
DB_URL=jdbc:postgresql://db.example.com:5432/qtt
DB_USER=qtt
DB_PASSWORD=change-me
```

For TLS to the database, add the driver's parameters to the URL, for example `?sslmode=verify-full`.

## SQL Server

```sql
CREATE DATABASE qtt;
CREATE LOGIN qtt WITH PASSWORD = 'Change-me-1';
USE qtt;
CREATE USER qtt FOR LOGIN qtt;
ALTER ROLE db_owner ADD MEMBER qtt;
```

```bash
DB_URL=jdbc:sqlserver://db.example.com:1433;databaseName=qtt;encrypt=true
DB_USER=qtt
DB_PASSWORD=Change-me-1
```

Templates are stored as `nvarchar(max)`, so any language is kept intact. (Databases created by QTT 1.x used
`varchar(max)`; 2.0 converts the column at first start.)

## Derby

Derby needs no setup: the database lives in `/opt/qtt/data/database` inside the container. Mount a volume at
`/opt/qtt/data` to keep it, and run only one QTT instance on it. When running from source with `make run`, it is in
`query-service-app/target/data`, and `make build` deletes it.

## Connection pool

The pool holds up to 10 connections. Raise it for busy deployments with the variable for your database:

```bash
QUARKUS_DATASOURCE_POSTGRESQL_JDBC_MAX_SIZE=20   # or _MSSQL_ / _DERBY_
```

## Backup and restore

Back up the database with your usual tools. The template files under `/opt/qtt/data/templates` are written from the
database and don't need a separate backup. QTT's own configuration is environment variables, so keep your compose
files, Quadlet units or Kubernetes manifests (and any custom keystore) in version control or your secret store.

**PostgreSQL**

```bash
pg_dump -h db.example.com -U qtt -Fc qtt > qtt-$(date +%F).dump
pg_restore -h db.example.com -U qtt --clean -d qtt qtt-2026-11-28.dump
```

**SQL Server**

```sql
BACKUP DATABASE qtt TO DISK = N'/var/opt/mssql/backup/qtt.bak' WITH INIT;
RESTORE DATABASE qtt FROM DISK = N'/var/opt/mssql/backup/qtt.bak' WITH REPLACE;
```

**Derby**: stop QTT so the files are consistent, then copy the volume:

```bash
docker stop qtt
docker run --rm -v qtt-data:/data -v "$PWD":/backup docker.io/library/busybox:1.36 \
  tar czf /backup/qtt-data-$(date +%F).tgz -C /data .
docker start qtt
```

If datasource passwords are encrypted, a backup is only usable with the same `PASSWORD_ENCRYPTION_KEY` and
`PASSWORD_ENCRYPTION_SALT`; keep them with your backups, separately secured.

## Moving to another database

QTT has no built-in tool to copy its configuration between database types (for example from Derby to PostgreSQL).
Recreate it through the management API instead:

1. Start a second QTT on the new database.
2. Read the datasources and routes from the old one (`GET /queryrest/api/datasources`, `GET /queryrest/api/routes`).
3. Create them on the new one (`POST /queryrest/api/datasources` with each password, then `POST /queryrest/api/routes/{id}`
   with each template, graphmart, layers, access and caching settings). See the [API Reference](../reference/api.md).
4. Recreate API keys on the new instance and hand the new keys to their applications (keys can't be copied: only
   their hashes are stored).
5. Switch traffic over and retire the old instance.

Metrics and health history are not carried over.
