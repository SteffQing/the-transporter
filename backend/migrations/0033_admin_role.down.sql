DROP INDEX IF EXISTS users_admin_role_idx;
ALTER TABLE users DROP CONSTRAINT IF EXISTS users_role_check;
UPDATE users SET role = admin_role WHERE admin_role IS NOT NULL;
ALTER TABLE users ADD CONSTRAINT users_role_check CHECK (role IN ('rider', 'driver', 'admin', 'super_admin'));
ALTER TABLE users DROP COLUMN admin_role;
