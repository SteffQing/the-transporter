# Deploying on a $1-3/month VPS

Everything runs on one small server (512MB-1GB RAM):

| Process | Rough RAM | Notes |
|---|---|---|
| Postgres 16 + PostGIS | 60-120MB | Installed with apt, tuned small (below) |
| Go API | 15-30MB | One static binary, run by systemd |
| Caddy | 20-30MB | HTTPS + serves the three web apps as static files |

No Node, no Redis, no routing server. Web apps are plain files.

## Steps (Ubuntu/Debian)

1. `apt install postgresql postgresql-16-postgis-3 caddy`
2. Create the database and user, as in `deploy/docker-compose.dev.yml`.
3. Small-memory Postgres settings in `postgresql.conf`:
   ```
   shared_buffers = 64MB
   work_mem = 4MB
   max_connections = 20
   ```
4. On your PC: `cd backend && make build`, then copy `bin/api` and a prod `.env` to the server.
5. Install `deploy/transporter-api.service` into `/etc/systemd/system/`, then
   `systemctl enable --now transporter-api`.
6. Copy each web app's build output to `/srv/landing`, `/srv/webapp`, `/srv/admin`.
7. Put `deploy/Caddyfile` at `/etc/caddy/Caddyfile` and `systemctl reload caddy`.

Migrations run automatically when the API starts.

Back up Postgres daily (`pg_dump` to a free storage bucket); the server itself is disposable.
