# Railway deployment (temporary POC)

Demo/synthetic data only. No authentication is added: every `/api/**` endpoint is public once deployed.

## What is in the repo

| File | Purpose |
|---|---|
| `Dockerfile` | Maven (Temurin 25) build, tests skipped → `eclipse-temurin:25-jre` runtime, `SPRING_PROFILES_ACTIVE=railway`. |
| `railway.json` | Dockerfile builder, healthcheck `GET /api/action-logs` (touches Postgres + Mongo), restart on failure. |
| `.dockerignore` | Keeps the local, gitignored `application.properties` (contains secrets) out of the image. |
| `src/main/resources/application-railway.properties` | Self-contained env-based config (used instead of the gitignored `application.properties`). |

Local runs are unchanged (default profile, `application.properties`, CORS `http://localhost:5173`).

## 1. Railway services

1. New project → **+ New → Database → PostgreSQL** (keep the service name `Postgres`).
2. **+ New → Database → MongoDB** (keep the service name `MongoDB`).
3. Restore the data (section 2) **before** the first backend deploy — Hibernate `validate` fails on an empty DB.
4. **+ New → GitHub Repo** → this backend repo (requires the code to be committed and pushed), **or** from the repo
   root run `railway link` then `railway up` (uploads the working tree, respects `.gitignore`; no commit needed).
   Railway detects `railway.json` / `Dockerfile` automatically.
5. Backend service → **Variables** (raw editor):

   ```
   PGHOST=${{Postgres.PGHOST}}
   PGPORT=${{Postgres.PGPORT}}
   PGUSER=${{Postgres.PGUSER}}
   PGPASSWORD=${{Postgres.PGPASSWORD}}
   PGDATABASE=${{Postgres.PGDATABASE}}
   MONGODB_URI=${{MongoDB.MONGO_URL}}
   MONGODB_DATABASE=WarehouseManagementLogDB
   CORS_ALLOWED_ORIGINS=https://<web-frontend>.up.railway.app,http://localhost:5173
   GOOGLE_MAPS_API_KEY=<optional>
   ```

   - Do not set `PORT`; Railway injects it and the app binds to it (`server.port=${PORT:8080}`).
   - `CORS_ALLOWED_ORIGINS` is comma-separated; wildcard patterns such as `https://*.up.railway.app` work. Native
     mobile apps are not subject to CORS.
   - Without `GOOGLE_MAPS_API_KEY` the app runs; warehouse DTOs just get no geocoded coordinates.
   - Optional: `JPA_SHOW_SQL=true` (SQL logging, off by default), `JDBC_DATABASE_URL=jdbc:postgresql://…` (overrides
     `PGHOST/PGPORT/PGDATABASE`).
6. Backend service → **Settings → Networking → Generate Domain** → `https://<backend>.up.railway.app`.
7. Check: `GET https://<backend>.up.railway.app/api/warehouses/MA343/route?to=T1` → 200, `totalCost` 26.

## 2. PostgreSQL data (required)

The dump contains the full schema (all SpotPointer migrations through `V20261204_7`) and data: warehouses, rooms,
products, orders, users, MA343 floorplan/beacons, storage places, SpotTasks. Do not run the `db/migration` scripts
on Railway.

1. Fresh dump from the local dev container (PowerShell, repo root; output outside the repo):

   ```powershell
   [xml]$ws = Get-Content .idea\workspace.xml -Raw; $u = ($ws.SelectNodes("//env[@name='POSTGRES_USER']") | Select -First 1).value
   $f = "WarehouseManagementDB_railway_$(Get-Date -Format yyyyMMdd_HHmmss).dump"
   docker exec wms-databases-postgres-1 pg_dump -U $u -d WarehouseManagementDB -Fc --no-owner --no-privileges -f /tmp/rw.dump
   docker cp wms-databases-postgres-1:/tmp/rw.dump "D:\uni\sem6\DB\wms-backups\$f"; docker exec wms-databases-postgres-1 rm /tmp/rw.dump
   ```

2. Railway → Postgres service → **Variables** → copy `DATABASE_PUBLIC_URL`
   (`postgresql://postgres:…@<x>.proxy.rlwy.net:<port>/railway`). Current templates (CLI `railway add --database`)
   create no public proxy and no `DATABASE_PUBLIC_URL`; create a temporary one with
   `railway tcp-proxy create --port 5432 --service Postgres` (Mongo: `--port 27017 --service MongoDB`), build the URL
   from `PGUSER`/`PGPASSWORD`/`PGDATABASE` + the proxy endpoint, and `railway tcp-proxy delete <id> --yes` after the
   restore. Check the server version:
   `docker run --rm postgres:17 psql "<DATABASE_PUBLIC_URL>" -c "select version()"`.
3. Restore into the empty database (client version must be ≥ 17 = local dump version; use `postgres:18` if Railway
   provisioned PostgreSQL 18, which restores the PG 17 dump without errors):

   ```powershell
   docker run --rm -v "D:\uni\sem6\DB\wms-backups:/backup:ro" postgres:17 `
     pg_restore --no-owner --no-privileges --exit-on-error -d "<DATABASE_PUBLIC_URL>" /backup/<file>.dump
   ```

   - If Railway runs PostgreSQL 16, use the same command without `--exit-on-error` and ignore only
     `unrecognized configuration parameter "transaction_timeout"`.
   - To redo a restore into a non-empty DB add `--clean --if-exists`.
4. Verify:
   `docker run --rm postgres:17 psql "<DATABASE_PUBLIC_URL>" -c "select (select count(*) from orders) orders, (select count(*) from spot_task) tasks, (select count(*) from warehouse_map) maps, (select count(*) from floorplan_shelf_slot) slots, (select count(*) from application_user) users"`
   — compare with the same query on the local DB.

## 3. MongoDB audit data (optional)

MongoDB itself is required (every mutation writes an audit entry; `/api/action-logs` and the healthcheck read it).
Migrating the existing audit history (`WarehouseManagementLogDB.action_logs`, ~80 documents) is optional.

```powershell
[xml]$ws = Get-Content .idea\workspace.xml -Raw; $m = ($ws.SelectNodes("//env[@name='MONGODB_URI']") | Select -First 1).value
$f = "WarehouseManagementLogDB_railway_$(Get-Date -Format yyyyMMdd_HHmmss).archive.gz"
docker exec -e U=$m wms-databases-mongo-1 sh -c 'mongodump --uri="$U" --db=WarehouseManagementLogDB --archive=/tmp/rw.archive.gz --gzip --quiet'
docker cp wms-databases-mongo-1:/tmp/rw.archive.gz "D:\uni\sem6\DB\wms-backups\$f"; docker exec wms-databases-mongo-1 rm /tmp/rw.archive.gz

# Railway → MongoDB service → Variables → MONGO_PUBLIC_URL
docker run --rm -v "D:\uni\sem6\DB\wms-backups:/backup:ro" mongo:8.0 `
  mongorestore --uri "<MONGO_PUBLIC_URL>" --gzip --archive=/backup/<file>.archive.gz --nsInclude "WarehouseManagementLogDB.*"
```

## 4. Clients

- Web (Vite): build with `VITE_BACKEND_API_URL=https://<backend>.up.railway.app/api` and add the web origin to
  `CORS_ALLOWED_ORIGINS`.
- Mobile: point the API base URL to `https://<backend>.up.railway.app/api`.

## 5. Lab 4 TEST project (GitHub Actions CD)

A separate Railway project `wms-lab4-test` (`324fc033-76aa-4c62-814b-62991096a367`, environment `production`
`c957d478-46f8-4a24-a467-32a7757ccc99`) hosts `warehouse-backend-test`
(<https://warehouse-backend-test-production.up.railway.app>), `warehouse-web-test`, Postgres 18 and MongoDB 8. The POC
project is never touched.

- Deployment uses Railway's GitHub integration (project tokens are unavailable on the Limited Trial): only
  `warehouse-backend-test` is connected to this repository, trigger branch `master`, **Wait for CI** enabled. PR deploys
  are off. Railway builds the `Dockerfile` from the commit.
- Wait for CI: the deployment stays `WAITING` until all GitHub Actions workflows of the commit finish; a failed
  `Backend CI` run skips it. Do not set `cancel-in-progress` for other workflows that must gate deploys.
- Railway reports the result as a GitHub deployment (environment `wms-lab4-test / production`, creator
  `railway-app[bot]`). `.github/workflows/backend-smoke-test.yml` (`deployment_status`) then runs read-only
  `.github/scripts/smoke-test.sh <url>`: `/api/action-logs`, `/api/warehouses` (contains `MA343`) and
  `/api/warehouses/MA343/floorplan`; a failed Railway deployment fails the workflow. The TEST runtime has no platform
  healthcheck and Railway reports success before the JVM is up, so the smoke job waits 60 s and then for HTTP 200.
  Smoke failures are reported, not rolled back.
- Verify the gate via API: `deploymentTriggers(projectId, environmentId, serviceId)` → `branch: master`,
  `checkSuites: true`.
- Databases are restored once manually and are never initialized, migrated or seeded by the pipeline; apply schema
  scripts manually (section "Database schema changes" in `AGENTS.md`) before pushing code that depends on them.

## Verified locally (2026-12-05)

Image built from the working tree without `application.properties`; dump restored with the commands above into fresh
`postgres:17` (`postgres`/`railway`) and authenticated `mongo:8.0` containers; container started with only the Railway
variables (`PORT=9099`, `PG*`, `MONGODB_URI` without database path, wildcard CORS) → floorplan, route (MA343 T1 = 26),
SpotTasks, login, action logs 200; storage place create 201 + audit entry written; CORS preflight allowed for listed
and wildcard origins, 403 for others. Default local profile still allows only `http://localhost:5173`.
