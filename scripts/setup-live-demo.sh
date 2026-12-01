#!/usr/bin/env bash
set -euo pipefail
umask 077

cd -- "$(dirname -- "${BASH_SOURCE[0]}")/.."
start_only=false
case "${*}" in
    '') ;;
    --start-only) start_only=true ;;
    *) echo 'Usage: bash scripts/setup-live-demo.sh [--start-only]' >&2; exit 2 ;;
esac
working_tree=$(git rev-parse --show-toplevel 2>/dev/null || pwd -P)
working_tree=$(realpath -e -- "$working_tree")
demo_root=$(realpath -m -- "${MEDIARY_DEMO_DIRECTORY:-$HOME/tmp/mediary-live-demo}")
case "$demo_root" in
    "$working_tree"|"$working_tree"/*)
        echo 'The demo directory must be outside the Git working tree.' >&2
        exit 1
        ;;
esac
port=33318
mkdir -p -- "$demo_root"
if [[ $(stat -c '%u:%a' "$demo_root") != "$UID:700" ]]; then
    echo "Demo directory must be owned by the current user and have mode 700." >&2
    exit 1
fi
for path in data admin.cnf dbeaver.cnf init.sql setup.lock app-setup.lock web web-accounts.json; do
    if [[ -L $demo_root/$path ]]; then
        echo "Demo paths must not be symlinks: $path" >&2
        exit 1
    fi
done
for path in admin.cnf dbeaver.cnf init.sql web-accounts.json; do
    if [[ -e $demo_root/$path ]] &&
        [[ ! -f $demo_root/$path || $(stat -c '%u:%a:%h' "$demo_root/$path") != "$UID:600:1" ]]; then
        echo "Demo credential files must be owner-only regular files: $path" >&2
        exit 1
    fi
done
exec 9>"$demo_root/setup.lock"
flock -n 9 || { echo 'Demo setup already running.' >&2; exit 1; }

data="$demo_root/data"
socket="$demo_root/mysql.sock"
# A Unix socket pathname on Linux must fit in 107 bytes.
if (( ${#socket} > 107 )); then
    echo 'Choose a shorter MEDIARY_DEMO_DIRECTORY for the demo socket.' >&2
    exit 1
fi
admin_file="$demo_root/admin.cnf"
operator_file="$demo_root/dbeaver.cnf"
export MYSQL_TEST_LOGIN_FILE="$demo_root/no-login-path"
new_instance=false
random_password() { od -An -N24 -tx1 /dev/urandom | tr -d ' \n'; }

if [[ ! -e $data && ! -e $admin_file && ! -e $operator_file ]]; then
    if [[ $start_only == true ]]; then
        echo 'No persistent demo instance found. Run setup without --start-only first.' >&2
        exit 1
    fi
    new_instance=true
    admin_password=$(random_password)
    operator_password=$(random_password)
    printf '[client]\nuser=root\npassword=%s\n' "$admin_password" > "$admin_file"
    printf '[client]\nuser=mediary_demo_operator\npassword=%s\n' "$operator_password" > "$operator_file"
    printf "ALTER USER 'root'@'localhost' IDENTIFIED BY '%s';\n" "$admin_password" > "$demo_root/init.sql"
    unset admin_password operator_password
    mysqld --no-defaults --initialize-insecure --datadir="$data" --log-error="$demo_root/init.log"
elif [[ ! -d $data/mysql || ! -f $admin_file || ! -f $operator_file ]]; then
    echo 'Incomplete demo instance. Inspect its directory before retrying.' >&2
    exit 1
fi

client=(mysql --defaults-file="$admin_file" --protocol=SOCKET --socket="$socket" --batch --raw)
if ! "${client[@]}" --skip-column-names -e 'SELECT 1' >/dev/null 2>&1; then
    start_options=()
    if [[ $new_instance == true || -f $demo_root/init.sql ]]; then
        start_options=(--init-file="$demo_root/init.sql")
    fi
    systemd-run --user --collect --quiet --unit=mediary-live-demo-mysql --property=Type=exec \
        "$(command -v mysqld)" --no-defaults --datadir="$data" --socket="$socket" \
        --pid-file="$demo_root/mysql.pid" --port="$port" --bind-address=127.0.0.1 \
        --mysqlx=OFF --skip-log-bin --log-error="$demo_root/server.log" \
        "${start_options[@]}"
    for ((attempt = 0; attempt < 100; attempt++)); do
        if "${client[@]}" -e 'SELECT 1' >/dev/null 2>&1; then
            break
        fi
        if ! systemctl --user is-active --quiet mediary-live-demo-mysql.service; then break; fi
        sleep .2
    done
fi

identity=$("${client[@]}" --skip-column-names -e "SELECT CONCAT(@@datadir, '|', @@port, '|', @@socket)")
if [[ $identity != "$data/|$port|$socket" ]]; then
    echo 'Unexpected MySQL instance. Setup aborted before executing DDL or fixtures.' >&2
    exit 1
fi
if [[ $start_only == true ]]; then
    "${client[@]}" --database=mediary_demo_db --skip-column-names -e 'SELECT 1 FROM review LIMIT 1' >/dev/null
    printf 'Persistent demo database: 127.0.0.1:%s/mediary_demo_db\n' "$port"
    exit 0
fi
if [[ -f $demo_root/init.sql ]]; then
    # The authenticated connection has established that initialization succeeded.
    unlink "$demo_root/init.sql"
fi

"${client[@]}" -e 'CREATE DATABASE IF NOT EXISTS mediary_demo_db CHARACTER SET utf8mb4'
db=("${client[@]}" --database=mediary_demo_db)
target_demo() {
    sed -E -e 's/^USE mediary(_test)?_db;$/USE mediary_demo_db;/' \
        -e "s/TABLE_SCHEMA = 'mediary_db'/TABLE_SCHEMA = 'mediary_demo_db'/"
}

target_demo < database/01_schema.sql | "${db[@]}" > "$demo_root/schema.tsv"
legacy_names=$("${db[@]}" --skip-column-names -e "
    SELECT EXISTS (SELECT 1 FROM app_user
       WHERE password_hash = 'disabled-synthetic-account'
         AND username REGEXP '^ece_fixture_[0-9]*[13579]$')
       OR EXISTS (SELECT 1 FROM media
       WHERE summary = '[ECE_REVIEW_FIXTURE_V1]' AND title REGEXP '^ECE Fixture Title [0-9]*[13579]$')")
if [[ $legacy_names != 0 ]]; then
    echo 'Legacy fixture names detected. Use --start-only to preserve the existing dataset.' >&2
    exit 1
fi
{
    printf 'SET @mediary_demo_balanced_names = 1;\n'
    target_demo < database/ece/06_review_bulk_load.sql
} | "${db[@]}" | tee "$demo_root/review-load.tsv"
"${db[@]}" < database/demo/01_list_fixture.sql | tee "$demo_root/list-load.tsv"
target_demo < database/ece/07_library_activity_view.sql | "${db[@]}"
awk '/^-- Quick verification of the view/{exit} {print}' database/04_idil_view_and_analytics.sql |
    target_demo | "${db[@]}"

{
    cat database/demo/02_counts_and_constraints.sql
    target_demo < database/ece/12_review_dataset_audit.sql
} > "$demo_root/01_counts_and_integrity.sql"

{
    printf 'USE mediary_demo_db;\n'
    awk '/^-- 2\. ANALYTICAL QUERY/{printing=1} /^-- 4\. DISJOINT/{exit} printing' database/04_idil_view_and_analytics.sql
    for query in database/ece/{08_recent_reviewers,09_book_completion_cohorts,10_weekly_rating_trends}.sql; do
        printf '\n'
        cat "$query"
    done
} > "$demo_root/02_five_analytical_queries.sql"

index=idx_review_status_date_media_user_rating
query=database/ece/08_recent_reviewers.sql
# Reuse the exact index definition from the existing evidence.
index_ddl=$(awk '/^CREATE INDEX idx_review_status_date_media_user_rating$/{printing=1} printing{print; if(/;$/) exit}' database/ece/11_review_indexes.sql)
index_exists=$("${db[@]}" --skip-column-names -e "
    SELECT COUNT(*) FROM information_schema.STATISTICS
    WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='review' AND INDEX_NAME='$index'")
if [[ $index_exists != 0 ]]; then
    "${db[@]}" -e "DROP INDEX $index ON review"
fi
{
    printf 'USE mediary_demo_db;\n-- Run the whole script to restore the index after the comparison.\n'
    printf 'DROP INDEX %s ON review;\n' "$index"
    printf "SELECT 'Before adding the review index' AS phase;\nEXPLAIN ANALYZE\n"
    cat "$query"
    printf "\n%s\nSELECT 'After adding the review index' AS phase;\nEXPLAIN ANALYZE\n" "$index_ddl"
    cat "$query"
    printf "\nSHOW INDEX FROM review WHERE Key_name = '%s';\n" "$index"
} > "$demo_root/03_review_index_comparison.sql"
{
    printf 'EXPLAIN ANALYZE\n'
    cat "$query"
} | "${db[@]}" > "$demo_root/plan-before.txt"
"${db[@]}" -e "$index_ddl"
{
    printf 'EXPLAIN ANALYZE\n'
    cat "$query"
} | "${db[@]}" > "$demo_root/plan-after.txt"

operator_password=$(sed -n 's/^password=//p' "$operator_file")
[[ $operator_password =~ ^[a-f0-9]{48}$ ]]
"${db[@]}" <<SQL
CREATE USER IF NOT EXISTS 'mediary_demo_operator'@'127.0.0.1' IDENTIFIED BY '$operator_password';
GRANT SELECT, SHOW VIEW ON mediary_demo_db.* TO 'mediary_demo_operator'@'127.0.0.1';
GRANT INDEX ON mediary_demo_db.review TO 'mediary_demo_operator'@'127.0.0.1';
SQL
unset operator_password
operator=(mysql --defaults-file="$operator_file" --protocol=TCP --host=127.0.0.1 --port="$port" --database=mediary_demo_db --batch --raw)

# New connections using the same network account as DBeaver, after the load commits.
"${operator[@]}" < "$demo_root/01_counts_and_integrity.sql" | tee "$demo_root/counts-and-integrity.tsv"
"${operator[@]}" < "$demo_root/02_five_analytical_queries.sql" > "$demo_root/query-results.tsv"
awk -F '\t' '
    $1 == "review" && $2 == 250000 {reviews=1}
    $1 == "TOTAL" && $2 == 271000 {total=1}
    /^orphan_lists\t/ {getline; related=($1==0 && $2==0 && $3==0 && $4==0 && $5==0)}
    /^reviews\t/ {getline; audit=($1==250000 && $2+$3==$1 && $4==2500 && $5==1000 &&
        $6==0 && $7==0 && $8==0 && $9==0 && $11==0)}
    END {exit !(reviews && total && related && audit)}
' "$demo_root/counts-and-integrity.tsv"

printf 'Persistent demo database: 127.0.0.1:%s/mediary_demo_db\nDemo SQL and results: %s\n' "$port" "$demo_root"
