# Deployments on deti-tqs-12.ua.pt

| Push after CI Gate | GitHub environment | Compose project and directory | GHCR tag |
| --- | --- | --- | --- |
| `dev` | staging | `ecodelivery` in `/opt/ecodelivery` | commit SHA |
| `main` with repository variable `PRODUCTION_ENABLED=true` | production | `ecodelivery-production` in `/opt/ecodelivery-production` | `production-<SHA>` |

PRs, tags, deletions and other branches never deploy. An unset production
switch leaves CI active. Promote a tested dev revision through a reviewed
dev-to-main PR. Record the staging SHA and review any difference on main.
The release builds the resulting main SHA again. This is source promotion,
without a guarantee of byte-identical images.

The reusable workflow serializes publication and deployment across the VM,
rejects stale branch heads before publication, before installation and after
pulling, and records the raw commit in each project's `deployed.sha` after
health checks. A push during an update must wait. A rerun may rebuild tags.
Keep the existing runner trusted and restrict changes to workflows. Both
installations share a Docker daemon, kernel and operator trust boundary.

## GitHub setup in order

1. Leave `PRODUCTION_ENABLED` absent or false. Under **Settings > Environments**
   restrict staging to branch `dev` and production to branch `main` using
   **Selected branches and tags**, without tag rules. For automatic delivery
   use PR review for promotion and no recurring environment approval.
2. Keep the existing self-hosted runner labels `linux` and `ecodelivery-deploy`.
   Confirm this repository has write access to all three GHCR packages.
   The caller grants contents read and packages write. The VM job reduces
   packages to read. The automatic GitHub token is sufficient. Keep CI secrets
   unchanged. Application secrets live only in the respective VM files.
3. Under **Settings > Rules > Rulesets** or **Branches**, require reviewed
   PRs and the GitHub Actions status `CI Gate` on both branches. Disable
   force pushes and restrict bypass. Retain existing requirements until
   verified on both PR targets. Do not require deployment jobs on PRs.
4. Merge the workflow files together on dev after older deployments finish.
   Verify staging before promotion. The consolidated CI Gate requires
   Repository Check, Backend Verification and Dependency Vulnerability Scan.
   Preserve independent checks and remove obsolete required status names.
5. Only after the VM review below, set **Settings > Secrets and variables >
   Actions > Variables > New repository variable** `PRODUCTION_ENABLED` to
   `true`. An environment variable defined only in the production environment
   is unavailable at the caller's job condition. Merge the release PR to main.
   Changing the switch alone triggers nothing.

## VM preflight and first bootstrap

Run in Bash as the existing deployment runner account during a quiet
maintenance window with no deployment running. Use a reviewed checkout
containing these changes. Never source either dotenv file into the shell.

```bash
set -euo pipefail
repo=$(git rev-parse --show-toplevel)
stage=/opt/ecodelivery
prod=/opt/ecodelivery-production
docker compose version
docker compose ls
docker ps --format 'table {{.Names}}\t{{.Ports}}'
sudo ss -lntup
free -h
vmstat 1 5
df -h /opt /var/lib/docker
docker stats --no-stream
docker volume inspect ecodelivery_postgres_data
docker network ls
docker volume ls
cat "$stage/deployed.sha"
test ! -e "$prod"
```

Stop on any existing production project, directory, volume or observation
network and investigate ownership. Do not reuse unknown resources. Confirm
a dedicated unused TCP port (1024-65535) with the university firewall and
test access from the intended client network after rollout. Only Nginx
publishes a production port. Use approved TLS termination or a restricted
trusted network before transmitting credentials. No TLS is provisioned here.

Staging limits total 2432 MiB including monitoring. Production adds 896 MiB
(256 database, 544 backend, 48 frontend, 48 simulator). On 3.7 GiB this
leaves about 460 MiB at simultaneous limits. Review peak CPU, VM and Docker
memory, runner and image extraction overhead, disk and backup capacity.
Stop if there is memory pressure, sustained swapping or inadequate headroom.
Do not run load tests concurrently. Arrange more capacity if needed.

Back up staging before migration. Keep backups private, move a verified
copy off-host and test restoration in isolation before enabling production.

```bash
umask 077
backup=$(mktemp -d "$HOME/eco-backup.XXXXXXXX")
cd "$stage"
export IMAGE_TAG="$(cat deployed.sha)"
docker compose --env-file .env -p ecodelivery -f docker-compose.deploy.yml \
  exec -T db sh -ec 'pg_dump -U "$POSTGRES_USER" -d "$POSTGRES_DB" -Fc' > "$backup/staging.dump"
test -s "$backup/staging.dump"
cp deployed.sha docker-compose.deploy.yml "$backup/"
sudo install -d -m 0700 -o "$(id -un)" -g "$(id -gn)" "$prod"
cd "$prod"
set -C
cat > .env <<'ENV'
PRODUCTION_FRONTEND_PORT=
POSTGRES_DB=
POSTGRES_USER=
POSTGRES_PASSWORD=
ECODELIVERY_JWT_SECRET=
ECODELIVERY_ADMIN_EMAIL=
ECODELIVERY_ADMIN_PASSWORD=
ECODELIVERY_TELEMETRY_API_KEY=
ECODELIVERY_DEMO_PASSWORD=
TELEMETRY_BIKE_IDS=
TELEMETRY_INTERVAL_SECONDS=30
ENV
set +C
chmod 600 .env
vi .env
```

Use a plain decimal port, distinct database and role, independent strong
credentials, a JWT secret of at least 32 bytes and a separate telemetry key.
Use literal dotenv values without shell references. Set the optional demo
password only for authorized role demos. Production enforces security and
the existing seed on an empty database. The sample company, three couriers,
two hubs and four bikes come from DataSeeder. Production adds
`ECODELIVERY_SEED_DEMO_SCENARIO=true` to simulate bike usage for a period of a month. 
Existing records are preserved. Staging defaults this flag to true
and accepts an override in its own dotenv file. Use bike ID 1 only for a
fresh seed and verify it after startup. Never import the staging dump.
Optional simulator and courier-return settings follow `ProjX/.env.example`.

Keep the staging file unchanged. It uses POSTGRES_DB, POSTGRES_USER,
POSTGRES_PASSWORD, IMAGE_PREFIX, FRONTEND_PORT, ECODELIVERY_SECURITY_ENABLED,
ECODELIVERY_SEED_ENABLED, the same application variable names with separate
values, TELEMETRY_BIKE_IDS and GRAFANA_ADMIN_USER/GRAFANA_ADMIN_PASSWORD.
CI supplies IMAGE_TAG to each project.

After independent review of the file, credentials, port and resources,
validate without starting services. The SHA below is for interpolation only.

```bash
cd "$prod"
IMAGE_TAG="$(git -C "$repo" rev-parse HEAD)" docker compose --env-file .env \
  -p ecodelivery-production -f "$repo/ProjX/docker-compose.production.yml" config --quiet
docker network create --driver bridge --internal ecodelivery-production-observation
sha256sum .env > .env.reviewed
```

Review again and renew the checksum whenever the production file changes.
The checksum guards accidental changes. The operator and runner remain
trusted. Complete GitHub step 5. Confirm the main deployment before enabling
production alerts. The following commands assume the same shell.

```bash
cd "$prod"
export IMAGE_TAG="$(cat deployed.sha)"
pc=(docker compose --env-file .env -p ecodelivery-production -f docker-compose.production.yml)
"${pc[@]}" ps
"${pc[@]}" exec -T prod-db sh -ec 'pg_isready -U "$POSTGRES_USER" -d "$POSTGRES_DB"'
port=$(sed -n 's/^PRODUCTION_FRONTEND_PORT=//p' .env)
curl -fsS "http://127.0.0.1:$port/" -o /dev/null
docker stats --no-stream
cat "$stage/deployed.sha" "$prod/deployed.sha"
```

Check the published frontend from an authorized external client, log in,
inspect the fictional records, confirm telemetry and check staging independently.
Enable production observation only after these checks.

```bash
touch "$stage/observe-production"
```

Re-run the latest successful current dev push workflow in GitHub Actions
or use the next reviewed dev push. This also redeploys staging. Only dev
refreshes monitoring. The overlay connects Prometheus and Blackbox to the
observation bridge and mounts production targets. Production PostgreSQL
stays on its private network. The production deployment checks the internal
`/actuator/health/database` response before recording the SHA.

Changes to shared rules must go through dev. A main push never regenerates
the shared targets or rules. If observation is already active during the
TCP-to-HTTP migration, coordinate the two releases. The new production
probe can fail until main serves the database health group. Verify all
three probes per environment after both deployments. Keep the marker and overlay
in subsequent monitoring operations. See [observability](observability.md)
for alert routing and verification. Record the PR, both SHAs, reachable URL,
sample data, dashboard and notification evidence for D4-D6.

## Recovery

Before subsequent releases repeat the backup procedure per project using
the correct database service (`prod-db` in production), retaining the
last healthy SHA, Compose and monitoring configuration. Hibernate uses
schema update. Confirm compatibility before rolling back application code.

1. Pause merges and wait for active deployments. Disable the production
   switch to block further production calls if necessary. Inspect the failed
   job logs, `docker compose ps`, recent logs and actual image tags using
   the affected project's explicit arguments. A failed run can leave changed
   containers or configuration despite an unchanged SHA marker.
2. Prefer a reviewed revert PR to the affected branch, with CI and automatic
   redeployment. For production re-enable the switch only after review.
   A stale workflow rerun is rejected. For a first failed bootstrap with no
   marker use the attempted run SHA for Compose inspection.
3. If immediate containment is necessary, stop only the affected production
   application with the production array above using
   `"${pc[@]}" stop telemetry-simulator prod-frontend prod-backend`.
   Preserve both databases. If schema recovery is needed, restore the matching
   backup into a new isolated database, verify it and plan a reviewed cutover.
   Never overwrite a live volume. Verify health, records, monitoring and both
   SHA markers after recovery.
