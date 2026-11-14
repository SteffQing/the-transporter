# Backups

**Status: a plan, not built yet.** Nothing in the repo takes backups today;
`deploy/README.md` only says to do it. This is what needs protecting and
the setup proposed for it.

## What must not be lost

| What | Where | If lost |
|---|---|---|
| Database | Postgres on the server | Everything: accounts, trips, bookings, who is owed a refund or payout |
| `DATA_KEY` | the server's `.env` | Saved NINs and bank account numbers become unreadable for good, even with a database backup |
| Rest of `.env` | the server | Recoverable (reissue Kuda, Ninja, SMTP keys) but slow |
| Uploads | `UPLOAD_DIR` | Only checks still waiting for review; people can upload again |

The server itself is disposable: binary, Caddyfile and web apps all rebuild
from this repo.

## Proposed setup

1. **Nightly database dump**, by a systemd timer on the server:
   `pg_dump --format=custom`, around 03:00 Lagos time.
2. **Encrypt before it leaves the server** with `age`, using a public key.
   The dump holds personal data, so the storage provider should never see
   it in the clear. The private key stays off the server.
3. **Upload with `rclone`** to free object storage. Cloudflare R2 and
   Backblaze B2 both give 10 GB free, which is years of dumps at our size.
   R2 is the suggestion (no download fees when restoring).
4. **Keep** 7 daily and 4 weekly copies; delete the rest.
5. **Uploads folder** goes in the same nightly run as a tar archive.
6. **Know when it breaks:** the script reports failure to Sentry, and the
   admin overview shows the age of the last good backup.

## Secrets are backed up by hand, once

`DATA_KEY`, the rest of `.env` and the `age` private key go in a password
manager and one offline copy. Never in the repo, never in the same bucket
as the dumps.

## Restoring

1. New server, follow `deploy/README.md`.
2. Download the latest dump, decrypt with the `age` private key.
3. `pg_restore --clean --if-exists -d transporter <file>`.
4. Put back `.env` with the same `DATA_KEY`, start the API.

**A backup that was never restored is a guess.** Do a test restore on your
PC once after setup, then every few months.

## What you'd lose at worst

Up to 24 hours of data. For money that is recoverable by hand, because
Kuda's own records show every transfer in and out. If a day is too much
later on, the next step is Postgres WAL archiving (continuous backup);
not worth the complexity before launch.

## To decide before building

- R2 or B2 (both may ask for a card at sign-up even on the free tier).
- Where the `age` private key and `DATA_KEY` copies will live.
- Whether nightly is enough for launch.
