#!/usr/bin/env bash
# Nightly backup: dump the database (and the uploads folder), encrypt both on
# this server, upload them to object storage, then delete old copies.
# Setup and restore steps: docs/backups.md.
#
# Reads the API's .env (DATABASE_URL, UPLOAD_DIR, SENTRY_DSN) plus:
#   BACKUP_REMOTE         rclone destination, e.g. r2:transporter-backups
#   BACKUP_AGE_RECIPIENT  age public key (age1...); only the matching private
#                         key, which is NOT on this server, can read a backup
#   BACKUP_KEEP_DAILY_DAYS / BACKUP_KEEP_WEEKLY_DAYS   default 7 / 28
set -Eeuo pipefail
umask 077

step="starting"

# Tell Sentry when a backup fails (same DSN as the API; skipped if unset).
report_failure() {
	[ -n "${SENTRY_DSN:-}" ] || return 0
	local key host project
	key=$(sed -E 's#^https?://([^@:]+).*#\1#' <<<"$SENTRY_DSN")
	host=$(sed -E 's#^https?://[^@]+@([^/]+)/.*#\1#' <<<"$SENTRY_DSN")
	project=${SENTRY_DSN##*/}
	curl -fsS -m 10 "https://$host/api/$project/store/" \
		-H "X-Sentry-Auth: Sentry sentry_version=7, sentry_key=$key, sentry_client=transporter-backup/1.0" \
		-H 'Content-Type: application/json' \
		-d "{\"message\":\"Backup failed while $1\",\"level\":\"error\",\"logger\":\"backup\",\"platform\":\"other\"}" \
		>/dev/null || true
}
trap 'echo "backup FAILED while $step" >&2; report_failure "$step"' ERR

: "${DATABASE_URL:?DATABASE_URL is not set}"
: "${BACKUP_REMOTE:?BACKUP_REMOTE is not set}"
: "${BACKUP_AGE_RECIPIENT:?BACKUP_AGE_RECIPIENT is not set}"
uploads_dir=${UPLOAD_DIR:-/var/lib/transporter/uploads}
keep_daily=${BACKUP_KEEP_DAILY_DAYS:-7}
keep_weekly=${BACKUP_KEEP_WEEKLY_DAYS:-28}

work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
stamp=$(date -u +%Y-%m-%dT%H%MZ)
db_file="$work/db-$stamp.dump.age"
uploads_file="$work/uploads-$stamp.tar.gz.age"

step="dumping the database"
pg_dump --format=custom --no-owner --no-privileges "$DATABASE_URL" | age -r "$BACKUP_AGE_RECIPIENT" -o "$db_file"
db_bytes=$(stat -c %s "$db_file")
# An empty database still dumps to a few KB; anything smaller means it broke.
[ "$db_bytes" -gt 1000 ]

step="archiving uploads"
uploads_bytes=0
if [ -d "$uploads_dir" ] && [ -n "$(ls -A "$uploads_dir")" ]; then
	tar -C "$uploads_dir" -czf - . | age -r "$BACKUP_AGE_RECIPIENT" -o "$uploads_file"
	uploads_bytes=$(stat -c %s "$uploads_file")
fi

step="uploading"
rclone copy "$work" "$BACKUP_REMOTE/daily" --include "*-$stamp.*"
if [ "$(date -u +%u)" = 7 ]; then # Sundays are also kept as the weekly copy
	rclone copy "$work" "$BACKUP_REMOTE/weekly" --include "*-$stamp.*"
fi

step="checking the upload"
rclone check "$work" "$BACKUP_REMOTE/daily" --one-way --include "*-$stamp.*"

# Old copies go only after a new one is safely up, so a run of failures
# never eats into the backups that exist.
step="deleting old backups"
rclone mkdir "$BACKUP_REMOTE/weekly" # until the first Sunday there is no weekly folder to look in
rclone delete "$BACKUP_REMOTE/daily" --min-age "${keep_daily}d"
rclone delete "$BACKUP_REMOTE/weekly" --min-age "${keep_weekly}d"

# The admin dashboard reads this to show when the last good backup ran.
step="recording the run"
psql "$DATABASE_URL" -q -v ON_ERROR_STOP=1 \
	-c "INSERT INTO backup_runs (db_bytes, uploads_bytes) VALUES ($db_bytes, $uploads_bytes)" \
	-c "DELETE FROM backup_runs WHERE finished_at < now() - interval '90 days'"

echo "backup ok: db-$stamp.dump.age ($db_bytes bytes), uploads $uploads_bytes bytes"
