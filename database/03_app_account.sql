-- Run as MySQL administrator. CHANGE THE PASSWORD before executing.
CREATE USER IF NOT EXISTS 'mediary_app'@'localhost' IDENTIFIED BY 'change_me_local';
GRANT SELECT, INSERT, UPDATE, DELETE ON mediary.* TO 'mediary_app'@'localhost';
-- Final report must additionally demonstrate role-based GRANT/REVOKE for admin vs standard roles.
