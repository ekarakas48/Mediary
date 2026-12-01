#!/usr/bin/env bash
set -euo pipefail

cd -- "$(dirname -- "${BASH_SOURCE[0]}")/.."
scratch=$(mktemp -d /tmp/mediary-privileges.XXXXXXXX)
socket="$scratch/mysql.sock"
server_pid=
cleanup() {
    if [[ -n $server_pid ]]; then
        kill "$server_pid" 2>/dev/null || true
        wait "$server_pid" 2>/dev/null || true
    fi
    printf 'Isolated MySQL logs: %s\n' "$scratch" >&2
}
trap cleanup EXIT

mysqld --no-defaults --initialize-insecure --datadir="$scratch/data" --log-error="$scratch/init.log"
mysqld --no-defaults --datadir="$scratch/data" --socket="$socket" --pid-file="$scratch/mysql.pid" \
    --skip-networking --mysqlx=OFF --skip-log-bin --log-error="$scratch/server.log" &
server_pid=$!

# Keep client authentication independent of any development login paths.
export MYSQL_TEST_LOGIN_FILE="$scratch/no-login-path"
client=(mysql --no-defaults --protocol=SOCKET --socket="$socket" --batch --raw)
root=("${client[@]}" --user=root)
for ((attempt = 0; attempt < 100; attempt++)); do
    if MYSQL_PWD='' "${root[@]}" --execute='SELECT 1' >/dev/null 2>&1; then break; fi
    if ! kill -0 "$server_pid" 2>/dev/null; then break; fi
    sleep 0.1
done

admin() { MYSQL_PWD='' "${root[@]}" "$@"; }
schema() { admin --database=mediary_test_db "$@"; }
as_user() {
    local user=$1 password=$2 query=$3
    MYSQL_PWD="$password" "${client[@]}" --user="$user" --database=mediary_test_db --execute="$query"
}

allowed() {
    local user=$1 password=$2 query=$3 expected=$4 output
    printf '\n-- %s (expect success)\n%s\n' "$user" "$query"
    output=$(as_user "$user" "$password" "$query")
    printf '%s\n' "$output"
    grep -Fxq -- "$expected" <<< "$output"
    printf '%s\n' 'PASS: expected result returned'
}

denied() {
    local user=$1 password=$2 query=$3 output code
    printf '\n-- %s (expect denial)\n%s\n' "$user" "$query"
    if output=$(as_user "$user" "$password" "$query" 2>&1); then
        printf 'Unexpected success: %s\n' "$output" >&2
        return 1
    else
        code=$?
    fi
    printf '%s\n' "$output"
    [[ $code -eq 1 && $output == *'ERROR 1142 (42000)'* ]]
    printf '%s\n' 'PASS: server denied the operation'
}

apply_sql() {
    printf '\n-- As MySQL administrator: %s\n' "$1"
    cat "$1"
    admin < "$1"
}

printf '%s\n' 'CREATE DATABASE mediary_test_db CHARACTER SET utf8mb4;'
admin --execute='CREATE DATABASE mediary_test_db CHARACTER SET utf8mb4'
schema --execute='SELECT VERSION() AS mysql_version, DATABASE() AS schema_name, @@skip_networking AS tcp_disabled'
# Execute the documented setup order, mapping the schema name into this private instance.
for fixture in database/01_schema.sql database/02_sample_data.sql; do
    printf '\n-- Setup: %s (mapped to mediary_test_db)\n' "$fixture"
    sed -e 's/^USE mediary_db;$/USE mediary_test_db;/' \
        -e "s/TABLE_SCHEMA = 'mediary_db'/TABLE_SCHEMA = 'mediary_test_db'/" "$fixture" | schema
done

account_sql=$(sed 's/ON mediary_db\.\*/ON mediary_test_db.*/' database/03_app_account.sql)
printf '\n-- Setup: database/03_app_account.sql (mapped to mediary_test_db)\n%s\n' "$account_sql"
app_password=$(admin --skip-column-names --execute="$account_sql" | cut -f3)
[[ -n $app_password ]]
schema --execute="SHOW GRANTS FOR 'mediary_user'@'localhost'"
allowed mediary_user "$app_password" \
    'SELECT COUNT(*) AS seeded_titles FROM media;' 3
allowed mediary_user "$app_password" "
START TRANSACTION;
INSERT INTO app_user (username, email, password_hash)
VALUES ('setup_fixture', 'setup_fixture@example.test', 'disabled-fixture');
UPDATE app_user SET role = 'Admin' WHERE username = 'setup_fixture' AND role = 'Standard';
SELECT CONCAT(username, ':', role) AS promoted_account FROM app_user WHERE username = 'setup_fixture';
DELETE FROM app_user WHERE username = 'setup_fixture';
SELECT COUNT(*) AS remaining_fixture_accounts FROM app_user WHERE username = 'setup_fixture';
ROLLBACK;" 'setup_fixture:Admin'
denied mediary_user "$app_password" 'CREATE TABLE app_ddl_probe (id INT);'

printf '\n%s\n' \
    "CREATE USER 'priv_reader'@'localhost' IDENTIFIED BY RANDOM PASSWORD;" \
    "CREATE USER 'priv_editor'@'localhost' IDENTIFIED BY RANDOM PASSWORD;"
reader_password=$(admin --skip-column-names --execute="CREATE USER 'priv_reader'@'localhost' IDENTIFIED BY RANDOM PASSWORD" | cut -f3)
editor_password=$(admin --skip-column-names --execute="CREATE USER 'priv_editor'@'localhost' IDENTIFIED BY RANDOM PASSWORD" | cut -f3)
[[ -n $reader_password && -n $editor_password ]]

profiles=database/privileges
apply_sql "$profiles/01_profiles.sql"
allowed priv_reader "$reader_password" 'SELECT note FROM privilege_probe WHERE id = 1;' initial
denied priv_reader "$reader_password" "UPDATE privilege_probe SET note = 'reader write' WHERE id = 1;"
denied priv_reader "$reader_password" "INSERT INTO privilege_probe VALUES (2, 'reader insert');"
allowed priv_editor "$editor_password" "
INSERT INTO privilege_probe VALUES (2, 'editor insert');
UPDATE privilege_probe SET note = 'editor update' WHERE id = 2;
SELECT note FROM privilege_probe WHERE id = 2;" 'editor update'
denied priv_editor "$editor_password" 'DELETE FROM privilege_probe WHERE id = 2;'

apply_sql "$profiles/02_grant_reader_update.sql"
allowed priv_reader "$reader_password" "
UPDATE privilege_probe SET note = 'reader update after grant' WHERE id = 1;
SELECT note FROM privilege_probe WHERE id = 1;" 'reader update after grant'
apply_sql "$profiles/03_revoke_reader_update.sql"
denied priv_reader "$reader_password" "UPDATE privilege_probe SET note = 'reader write after revoke' WHERE id = 1;"
allowed priv_reader "$reader_password" 'SELECT note FROM privilege_probe WHERE id = 1;' 'reader update after grant'
allowed priv_editor "$editor_password" "
UPDATE privilege_probe SET note = 'editor retains update' WHERE id = 2;
SELECT note FROM privilege_probe WHERE id = 2;" 'editor retains update'

apply_sql "$profiles/04_cleanup.sql"
printf '\nAll setup and privilege checks passed.\n'
