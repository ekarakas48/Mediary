-- Fresh installations only. Run as a MySQL administrator after creating mediary_db.
-- Store the generated password privately as MEDIARY_DB_PASSWORD.
CREATE USER 'mediary_user'@'localhost' IDENTIFIED BY RANDOM PASSWORD;
GRANT SELECT, INSERT, UPDATE, DELETE ON mediary_db.* TO 'mediary_user'@'localhost';
