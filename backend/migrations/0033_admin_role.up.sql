-- admin and super_admin are titles for the admin site, not what a person does
-- in the app. They move out of users.role into admin_role, so an admin can also
-- be a driver. users.role is now only the app role: rider or driver.
ALTER TABLE users ADD COLUMN admin_role text CHECK (admin_role IN ('admin', 'super_admin'));
UPDATE users SET admin_role = role WHERE role IN ('admin', 'super_admin');

ALTER TABLE users DROP CONSTRAINT IF EXISTS users_role_check;
UPDATE users SET role = CASE WHEN EXISTS (SELECT 1 FROM drivers d WHERE d.user_id = users.id) THEN 'driver' ELSE 'rider' END
	WHERE role IN ('admin', 'super_admin');
ALTER TABLE users ADD CONSTRAINT users_role_check CHECK (role IN ('rider', 'driver'));

CREATE INDEX users_admin_role_idx ON users (admin_role) WHERE admin_role IS NOT NULL;
