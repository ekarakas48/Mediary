# Mediary live database demonstration

## Prepare the persistent database

Run the initial load from the project root in a Linux login session as your regular user. The setup requires MySQL 8.0.18 or newer with `mysqld` and `mysql` on PATH, Bash, `flock`, a systemd user manager, and a free TCP port 33318. The development instance on port 3306 can stay running. If the demo database is already loaded, skip the initial load and launch the web application below.

```bash
bash scripts/setup-live-demo.sh
```

The runner starts a dedicated MySQL user service on `127.0.0.1:33318` with a private socket and its own data directory at `$HOME/tmp/mediary-live-demo/data`. This directory remains after the script exits. The default location is compatible with the Ubuntu MySQL AppArmor policy. To use a different persistent directory allowed by your MySQL installation, set `MEDIARY_DEMO_DIRECTORY` and use that same value each time. It must resolve outside the Git working tree. Keep this directory until the demonstration is over. Check service status with `systemctl --user status mediary-live-demo-mysql.service`.

The loader uses the actual Mediary schema and the existing set-based review loader, followed by two additional `INSERT ... SELECT` statements for custom lists and their memberships. The 1,500 lists reference the same titles whose rating aggregates were calculated from the 250,000 real fixture rows in `review`. The runner verifies the committed counts over a new TCP connection. It also checks review-pair uniqueness, foreign-key references, list sizes, subtype assignments, and stored rating aggregates. Both existing SQL views are available.

Demo fixture names use ECE for even fixture numbers and IDIL for odd ones. The initial data has 1,250 synthetic users and 500 synthetic titles under each name. Matching synthetic account emails use the same prefixes. The original evidence runner retains the original fixture names.

## Launch the demo web application

Run this from the project root after logging in, including after a reboot. The web launcher also requires JDK 17, Maven, Python 3, and the Linux `ss` command from iproute2.

```bash
bash scripts/run-demo-app.sh
```

The launcher starts the existing demo database without reloading its data. It starts Mediary at **http://127.0.0.1:8081/** using a private Spring configuration and a runtime account with `SELECT`, `INSERT`, `UPDATE`, and `DELETE` on `mediary_demo_db`. The repository's development configuration and its port 8080 application are independent.

The launcher creates and verifies the web accounts `mediary_live_standard` and `mediary_live_admin`. Their generated passwords are in the private `web-accounts.json` in the demo directory. Use separate browser profiles or private sessions for the two roles and the development app. Browser cookies are shared across ports on the same host.

Before submitting credentials, the launcher checks that systemd's demo Java process owns the loopback HTTP listener and has a live JDBC connection to `mediary_demo_db` on port 33318. Provisioning uses direct loopback HTTP and rejects redirects. The setup keeps MySQL administrator credentials in `admin.cnf` and the app's database password in `web/demo-runtime.properties`. These files are generated locally. Keep them private.

If the app is already running, the launcher verifies the existing process and accounts. To pick up a new build, stop only the demo application before launching again.

```bash
systemctl --user stop mediary-live-demo-app.service
bash scripts/run-demo-app.sh
```

To start only MySQL for DBeaver, use `bash scripts/setup-live-demo.sh --start-only`.

Run the launcher security regressions with `python3 -B -E scripts/test-demo-security.py -v` using Python 3.10 or newer. The checks use temporary paths and a loopback HTTP listener. They require no database.

## Connect with DBeaver

1. Create a **MySQL** connection. Set host to `127.0.0.1`, port to `33318`, database to `mediary_demo_db`, and username to `mediary_demo_operator`.
2. Enter the locally generated password from the private `dbeaver.cnf` in the demo directory. Keep that file and its contents off-screen. The account can read the demo schema and manage indexes on its `review` table.
3. Click **Test Connection**, then connect. If the local Connector/J driver reports that public key retrieval is disallowed, enable `allowPublicKeyRetrieval` for this loopback connection in **Driver properties**.
4. Open a SQL editor on this connection and confirm the target.

   ```sql
   SELECT DATABASE(), @@port, CURRENT_USER();
   ```

   Expect `mediary_demo_db`, `33318`, and the demo operator account. To open the generated SQL files, use **File → Open File**, then select the demo connection in the editor. Use **Execute SQL Script** for the entire file or **Execute SQL Statement** for the query at the cursor.

## Live sequence

| Step | File or action | What to show |
|---|---|---|
| 1 | `01_counts_and_integrity.sql` | Exact counts from all eight tables. The original fixture contributed 250,000 reviews and 271,000 base rows. Live web accounts and writes increase those totals. Point out the unique user–media key, eight foreign keys, and zero aggregate mismatches. |
| 2 | `02_five_analytical_queries.sql`, first query | Genre leaderboard by media type. Show the media, three subtype, and list membership joins, `GROUP BY`, `HAVING`, and `DENSE_RANK`. |
| 3 | Same file, second query | Above-average titles with at least three distinct curators. Show the four-table join and correlated subquery for the comparison with the title's own media type. |
| 4 | Same file, third query | Recent rated completions by reviewer. Show the three-table join, minimum activity threshold, and ranking window. |
| 5 | Same file, fourth query | Book completion by registration cohort. Show the `EXISTS` subquery for a finished screen title and the cohort aggregation. |
| 6 | Same file, fifth query | Weekly ratings by format. Show `LAG` for week-over-week change and the vote-weighted four-week rolling window. |
| 7 | `03_review_index_comparison.sql` | Run the whole script. It drops the named analytics index from the demo table, runs `EXPLAIN ANALYZE`, recreates the same index, runs the exact same query again, and ends with `SHOW INDEX`. Compare the actual access paths, row counts, and elapsed times. The script leaves the index installed. |

Initial setup writes `counts-and-integrity.tsv`, `query-results.tsv`, and `plan-before.txt` / `plan-after.txt` in the demo directory. Execute the SQL files for current data. Plan timings vary with caching and machine load. If step 7 is interrupted after the drop, run its `CREATE INDEX` statement once before repeating the comparison. The list-size audit describes the initial fixture and will also flag any new lists with other sizes.

To show that the app and DBeaver share the same database, sign in as the Standard user and open **ECE Fixture Title 0** and **My Library** to show the retained web review. In DBeaver, run the following before and after saving a review on another title. Refresh the SQL results after saving.

```sql
SELECT COUNT(*) AS reviews FROM mediary_demo_db.review;

SELECT r.review_id, m.title, r.rating, m.total_vote_count, m.average_rating
FROM mediary_demo_db.review r
JOIN mediary_demo_db.media m USING (media_id)
JOIN mediary_demo_db.app_user u USING (user_id)
WHERE u.username = 'mediary_live_standard'
ORDER BY r.review_id DESC;
```

## Command-line alternative

From the project root, after loading the dataset:

```bash
demo_dir="${MEDIARY_DEMO_DIRECTORY:-$HOME/tmp/mediary-live-demo}"
mysql --defaults-file="$demo_dir/dbeaver.cnf" --protocol=TCP \
  --host=127.0.0.1 --port=33318 --database=mediary_demo_db \
  < "$demo_dir/01_counts_and_integrity.sql"
```

Use the same connection command with `02_five_analytical_queries.sql` or `03_review_index_comparison.sql` as input. The index comparison changes only the demo index. Closing DBeaver leaves the demo database and its data available.
