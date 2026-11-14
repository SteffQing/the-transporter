#!/usr/bin/env bash
# Restore a database backup. Steps around it: docs/backups.md.
#
#   restore.sh <db-....dump.age> <age private key file> <database URL>
#
# Everything in the target database is replaced by the backup.
set -euo pipefail
if [ $# -ne 3 ]; then
	echo "usage: restore.sh <db-....dump.age> <age private key file> <database URL>" >&2
	exit 2
fi
backup=$1 key=$2 target=$3

age -d -i "$key" "$backup" | pg_restore --clean --if-exists --no-owner --no-privileges --exit-on-error -d "$target"
echo "restored $backup"
