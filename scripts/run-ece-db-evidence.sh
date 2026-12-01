#!/usr/bin/env bash
set -euo pipefail

cd -- "$(dirname -- "${BASH_SOURCE[0]}")/.."
scratch=$(mktemp -d /tmp/mediary-ece-db.XXXXXXXX)
socket="$scratch/mysql.sock"
server_pid=
cleanup() {
    if [[ -n $server_pid ]]; then
        kill "$server_pid" 2>/dev/null || true
        wait "$server_pid" 2>/dev/null || true
    fi
    printf 'Isolated server files: %s\n' "$scratch" >&2
}
trap cleanup EXIT

mysqld --no-defaults --initialize-insecure --datadir="$scratch/data" --log-error="$scratch/init.log"
mysqld --no-defaults --datadir="$scratch/data" --socket="$socket" --pid-file="$scratch/mysql.pid" \
    --skip-networking --mysqlx=OFF --skip-log-bin --log-error="$scratch/server.log" &
server_pid=$!
client=(mysql --no-defaults --skip-password --protocol=SOCKET --socket="$socket" --user=root --batch --raw)
for ((attempt = 0; attempt < 100; attempt++)); do
    if "${client[@]}" --execute='SELECT 1' >/dev/null 2>&1; then break; fi
    if ! kill -0 "$server_pid" 2>/dev/null; then break; fi
    sleep 0.1
done
"${client[@]}" --execute='CREATE DATABASE mediary_test_db'
db=("${client[@]}" --database=mediary_test_db)
for fixture in database/01_schema.sql database/02_sample_data.sql; do
    sed -e 's/^USE mediary_db;$/USE mediary_test_db;/' \
        -e "s/TABLE_SCHEMA = 'mediary_db'/TABLE_SCHEMA = 'mediary_test_db'/" "$fixture" |
        "${db[@]}" >/dev/null
done

ece=database/ece
"${db[@]}" --execute='SELECT VERSION() AS mysql_version, DATABASE() AS schema_name, @@skip_networking AS tcp_disabled'
printf '\n=== Initial fixture load ===\n'
"${db[@]}" < "$ece/06_review_bulk_load.sql" | tee "$scratch/initial-load.tsv"
printf '\n=== Repeat load on the same dataset ===\n'
"${db[@]}" < "$ece/06_review_bulk_load.sql" | tee "$scratch/repeat-load.tsv"

audit_dataset() {
    local audit_file=$1
    "${db[@]}" < "$ece/12_review_dataset_audit.sql" | tee "$audit_file"
    if ! awk -F '\t' 'NR == 2 {
        valid = ($1 == 250000 && $2 > 0 && $3 > 0 && $2 + $3 == $1 &&
            $4 == 2500 && $5 == 1000 && $6 == 0 && $7 == 0 &&
            $8 == 0 && $9 == 0 && $11 == 0)
    } END { exit !valid }' "$audit_file"; then
        "${db[@]}" --execute="
            SELECT m.media_id, m.average_rating, m.total_vote_count,
                   CAST(SUM(CAST(r.rating AS DECIMAL(14,12))) / NULLIF(COUNT(r.rating), 0) AS DECIMAL(4,2)) AS computed_average, COUNT(r.rating) AS computed_count
            FROM media m LEFT JOIN review r ON m.media_id = r.media_id
            GROUP BY m.media_id
            HAVING m.average_rating <> COALESCE(computed_average, 0)
                OR m.total_vote_count <> computed_count
            LIMIT 10" >&2
        return 1
    fi
}
awk -F '\t' 'NR == 2 { valid = ($1 == 2500 && $2 == 1000 && $3 == 250000) }
    END { exit !valid }' "$scratch/initial-load.tsv"
awk -F '\t' 'NR == 2 { valid = ($1 == 0 && $2 == 0 && $3 == 0) }
    END { exit !valid }' "$scratch/repeat-load.tsv"
printf '\n=== Verified dataset before index creation ===\n'
audit_dataset "$scratch/before.tsv"

"${db[@]}" < "$ece/07_library_activity_view.sql"
printf '\n=== Library activity view ===\n'
"${db[@]}" --execute="
    SELECT COUNT(*) AS view_rows, SUM(entries) AS entries, SUM(rating_count) AS ratings FROM v_library_activity;
    SELECT * FROM v_library_activity WHERE username = 'ece_fixture_0' ORDER BY media_type;"

queries=("$ece"/08_recent_reviewers.sql "$ece"/09_book_completion_cohorts.sql "$ece"/10_weekly_rating_trends.sql)
benchmark() {
    local phase=$1 query name run
    for query in "${queries[@]}"; do
        name=$(basename "$query" .sql)
        "${db[@]}" < "$query" > "$scratch/$name-$phase.tsv"
        for run in 1 2 3; do
            printf '\n=== %s %s run %s ===\n' "$phase" "$name" "$run"
            { printf 'EXPLAIN ANALYZE\n'; cat "$query"; } | "${db[@]}"
        done
    done
}

"${db[@]}" --execute='ANALYZE TABLE review, media, app_user' >/dev/null
benchmark before
"${db[@]}" < "$ece/11_review_indexes.sql"
"${db[@]}" --execute='ANALYZE TABLE review' >/dev/null
benchmark after

printf '\n=== Verified dataset after index creation ===\n'
audit_dataset "$scratch/after.tsv"
cmp "$scratch/before.tsv" "$scratch/after.tsv"
for query in "${queries[@]}"; do
    name=$(basename "$query" .sql)
    cmp "$scratch/$name-before.tsv" "$scratch/$name-after.tsv"
    printf '\n=== Query results: %s (identical before and after) ===\n' "$name"
    cat "$scratch/$name-after.tsv"
done

printf '\n=== Transaction and constraint proof ===\n'
"${db[@]}" < "$ece/13_review_transaction_proof.sql"
printf '\n=== Verified dataset after transaction proof ===\n'
audit_dataset "$scratch/final.tsv"
cmp "$scratch/before.tsv" "$scratch/final.tsv"
