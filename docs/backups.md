# Backups

Every night the server dumps the database, encrypts it, and uploads it to
Cloudflare R2 (free up to 10 GB). Scripts are in `deploy/backup/`.

## What is protected, and what isn't

| What | Where | Backed up by |
|---|---|---|
| Database: accounts, trips, bookings, who is owed money | Postgres | the nightly job |
| Uploads waiting for review | `UPLOAD_DIR` | the nightly job |
| `DATA_KEY` | the server's `.env` | **you, by hand** |
| The rest of `.env`, and the backup private key | the server / your PC | **you, by hand** |

**Without `DATA_KEY`, saved NINs and bank account numbers can't be read,
even from a perfect database backup.** Keep `DATA_KEY`, the `.env` and the
backup private key in a password manager plus one offline copy. Never in
this repo, never in the backups bucket.

The server itself is disposable: everything else rebuilds from this repo.

## How it works

`backup.sh`, run by a systemd timer at 03:00 Lagos time:

1. `pg_dump` the database and tar the uploads folder.
2. Encrypt both with [age](https://age-encryption.org) using a public key.
   The private key isn't on the server, so neither Cloudflare nor someone
   who breaks into the server can read old backups.
3. Upload to `daily/` in the bucket (and to `weekly/` on Sundays), then
   check the upload arrived intact.
4. Delete daily copies older than 7 days and weekly ones older than 28.
   Only after a successful upload, so failures never eat existing backups.
5. Record the run. The admin overview warns under "Needs you" when there
   has been no backup for 36 hours; a failed run also goes to Sentry.

One limit to know: the R2 token on the server can delete backups (it has
to, for step 4), so someone with full control of the server could wipe the
bucket. They still couldn't read anything in it.

Worst case otherwise, you lose 24 hours of data. Money in that window can be rebuilt
by hand from Kuda's own records.

## Set up (once)

**On your PC**

1. Install age, then `age-keygen -o transporter-backup.key`. It prints a
   public key (`age1...`). Save the file in your password manager.

**In Cloudflare**

2. R2 > create a bucket named `transporter-backups` (private).
3. R2 > Manage API tokens > create one with "Object Read & Write", limited
   to that bucket. Note the access key, secret and your account ID.

**On the server**

4. `apt install age rclone postgresql-client`
5. Copy `deploy/backup/backup.sh` to `/opt/transporter/backup.sh`.
6. Copy `backup.env.example` to `/opt/transporter/backup.env` and
   `rclone.conf.example` to `/opt/transporter/rclone.conf`; fill both in
   (the `age1...` public key, the R2 keys and account ID). Then
   `chown transporter: /opt/transporter/{backup.env,rclone.conf} && chmod 600` them.
7. Copy `transporter-backup.service` and `transporter-backup.timer` to
   `/etc/systemd/system/`, then:
   ```
   systemctl daemon-reload
   systemctl enable --now transporter-backup.timer
   systemctl start transporter-backup.service    # run one now
   journalctl -u transporter-backup -n 20        # should end with "backup ok"
   ```
8. Check the bucket has a `daily/db-....dump.age` file, and that the
   backup warning is gone from the admin overview.

## Restore

On a new server, after following `deploy/README.md` up to creating the
empty database:

```
rclone copy r2:transporter-backups/daily/db-<date>.dump.age .
deploy/backup/restore.sh db-<date>.dump.age transporter-backup.key "$DATABASE_URL"
```

Then put back `.env` with the **same `DATA_KEY`** and start the API.
Uploads, if needed: `age -d -i transporter-backup.key uploads-<date>.tar.gz.age | tar -xzf - -C "$UPLOAD_DIR"`.

**Do one test restore on your PC right after setup** (into the dev
database from `make db`), and again every few months. A backup nobody has
restored is a guess.

## Later, if a day of loss becomes too much

Postgres WAL archiving gives continuous backup. Not worth the complexity
before launch.
