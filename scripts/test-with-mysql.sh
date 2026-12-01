#!/usr/bin/env bash
set -euo pipefail

cd -- "$(dirname -- "${BASH_SOURCE[0]}")/.."
scratch=$(mktemp -d /tmp/mediary-mysql-test.XXXXXXXX)
socket="$scratch/mysql.sock"
export MEDIARY_TEST_DB_PORT=${MEDIARY_TEST_DB_PORT:-33317}
if [[ ! $MEDIARY_TEST_DB_PORT =~ ^[0-9]{1,5}$ ]] ||
   (( 10#$MEDIARY_TEST_DB_PORT < 1024 || 10#$MEDIARY_TEST_DB_PORT > 65535 )); then
    printf '%s\n' 'MEDIARY_TEST_DB_PORT must be between 1024 and 65535.' >&2
    exit 1
fi
export MEDIARY_TEST_DB_PASSWORD
MEDIARY_TEST_DB_PASSWORD=$(od -An -N24 -tx1 /dev/urandom | tr -d ' \n')

server_pid=
cleanup() {
    if [[ -n $server_pid ]]; then
        # Only signal the server started by this script.
        kill "$server_pid" 2>/dev/null || true
        wait "$server_pid" 2>/dev/null || true
    fi
    printf 'Test MySQL files and logs: %s\n' "$scratch"
}
trap cleanup EXIT

mysqld --no-defaults --initialize-insecure --datadir="$scratch/data" --log-error="$scratch/init.log"
mysqld --no-defaults --datadir="$scratch/data" --socket="$socket" --pid-file="$scratch/mysql.pid" \
    --port="$MEDIARY_TEST_DB_PORT" --bind-address=127.0.0.1 --mysqlx=OFF \
    --log-error="$scratch/server.log" &
server_pid=$!

mysql_local=(mysql --no-defaults --protocol=SOCKET --socket="$socket" --user=root)
for ((attempt = 0; attempt < 100; attempt++)); do
    if "${mysql_local[@]}" --execute='SELECT 1' >/dev/null 2>&1; then
        break
    fi
    if ! kill -0 "$server_pid" 2>/dev/null; then
        break
    fi
    sleep 0.1
done

# Bootstrap through the private socket, which cannot connect to the development server.
"${mysql_local[@]}" <<SQL
CREATE DATABASE mediary_test_db;
CREATE USER 'mediary_test_user'@'127.0.0.1' IDENTIFIED BY '${MEDIARY_TEST_DB_PASSWORD}';
GRANT SELECT, INSERT, UPDATE, DELETE, INDEX, CREATE VIEW ON mediary_test_db.* TO 'mediary_test_user'@'127.0.0.1';
SQL

for fixture in database/01_schema.sql database/02_sample_data.sql database/04_idil_view_and_analytics.sql; do
    sed -e 's/^USE mediary_db;$/USE mediary_test_db;/' \
        -e "s/TABLE_SCHEMA = 'mediary_db'/TABLE_SCHEMA = 'mediary_test_db'/" "$fixture" |
        "${mysql_local[@]}" --database=mediary_test_db >/dev/null
done

"${mysql_local[@]}" --execute="GRANT DROP ON mediary_test_db.v_media_catalog_enriched TO 'mediary_test_user'@'127.0.0.1'"

mvn clean test "$@"
