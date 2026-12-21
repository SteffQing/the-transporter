ALTER TABLE transfers DROP COLUMN IF EXISTS alerted_at;
ALTER TABLE checks DROP COLUMN IF EXISTS alerted_at;
DROP TABLE IF EXISTS alert_emails;
DELETE FROM device_tokens WHERE platform = 'web';
ALTER TABLE device_tokens DROP CONSTRAINT IF EXISTS device_tokens_platform_check;
ALTER TABLE device_tokens ADD CONSTRAINT device_tokens_platform_check CHECK (platform IN ('android'));
DROP TABLE IF EXISTS restrictions;
-- The old site can't tell the two apart, so plain admins lose their access
-- instead of gaining a super admin's.
UPDATE users SET role = 'rider' WHERE role = 'admin';
UPDATE users SET role = 'admin' WHERE role = 'super_admin';
ALTER TABLE users DROP CONSTRAINT IF EXISTS users_role_check;
ALTER TABLE users ADD CONSTRAINT users_role_check CHECK (role IN ('rider', 'driver', 'admin'));
