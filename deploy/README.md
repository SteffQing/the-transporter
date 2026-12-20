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

Back up Postgres nightly; the server itself is disposable. Setup is in `docs/backups.md` (scripts in `deploy/backup/`).

## Passkeys

Passkeys are tied to your domain. Two things make them work:

1. **API settings** (`.env`):
   ```
   PASSKEY_RP_ID=yourdomain.ng
   PASSKEY_ORIGINS=https://admin.yourdomain.ng,https://app.yourdomain.ng,android:apk-key-hash:<APP_HASH>
   ```
   Get the hash from the app's signing certificate SHA-256 (Play Console >
   App integrity, or `keytool -list -v -keystore your.jks`), then convert the
   hex fingerprint to base64url:
   `echo <HEX_WITHOUT_COLONS> | xxd -r -p | base64 | tr '+/' '-_' | tr -d '='`
   The committed sideload test key (`android/sideload-release.p12`) hashes to
   `android:apk-key-hash:KAxt-Q-EtAeGC0qgNIOcj-ayaOLc1Nx96xSJZJJN9o8`.

2. **Digital Asset Links**: serve `deploy/assetlinks.json` (with your package
   names and fingerprints filled in) at
   `https://yourdomain.ng/.well-known/assetlinks.json`. `web/landing` does this
   automatically: its build copies `deploy/assetlinks.json` to
   `/.well-known/assetlinks.json` in the static output. The file lists the
   sideload test key's fingerprint; once Play App Signing signs release builds,
   add Play's SHA-256 certificate fingerprint to the `sha256_cert_fingerprints`
   array as well.

Android won't offer passkeys for `localhost`. The landing site is deployed at
`https://transporter.robin-syndicate.xyz` and serves the assetlinks file there,
so that domain is the `PASSKEY_RP_ID`. Email codes work everywhere in the
meantime.
