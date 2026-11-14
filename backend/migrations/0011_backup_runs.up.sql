-- One row per successful backup, written by deploy/backup/backup.sh. The
-- admin dashboard reads the latest to warn when backups have stopped.
CREATE TABLE backup_runs (
    id             bigserial PRIMARY KEY,
    finished_at    timestamptz NOT NULL DEFAULT now(),
    db_bytes       bigint NOT NULL,
    uploads_bytes  bigint NOT NULL DEFAULT 0
);
