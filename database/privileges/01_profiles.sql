USE mediary_test_db;

CREATE TABLE privilege_probe (
    id INT PRIMARY KEY,
    note VARCHAR(80) NOT NULL
) ENGINE=InnoDB;
INSERT INTO privilege_probe VALUES (1, 'initial');

CREATE ROLE 'mediary_evidence_reader', 'mediary_evidence_editor';
GRANT SELECT ON mediary_test_db.privilege_probe TO 'mediary_evidence_reader';
GRANT SELECT, INSERT, UPDATE ON mediary_test_db.privilege_probe TO 'mediary_evidence_editor';
GRANT 'mediary_evidence_reader' TO 'priv_reader'@'localhost';
GRANT 'mediary_evidence_editor' TO 'priv_editor'@'localhost';
SET DEFAULT ROLE 'mediary_evidence_reader' TO 'priv_reader'@'localhost';
SET DEFAULT ROLE 'mediary_evidence_editor' TO 'priv_editor'@'localhost';

SHOW GRANTS FOR 'priv_reader'@'localhost' USING 'mediary_evidence_reader';
SHOW GRANTS FOR 'priv_editor'@'localhost' USING 'mediary_evidence_editor';
