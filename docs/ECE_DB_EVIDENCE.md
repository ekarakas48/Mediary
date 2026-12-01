# Mediary BIL372 — Ece’s review database evidence

Recorded on December 1, 2026 using MySQL Community Server 8.0.46 on Linux. The [raw MySQL output](ECE_DB_EXPLAIN_ANALYZE.txt) includes the server isolation check, both loads, all query results, 18 execution plans, and transaction assertions.

## Reproduce the evidence

From the Mediary project root, with the MySQL 8 server and client binaries installed:

```bash
bash scripts/run-ece-db-evidence.sh > /tmp/ece-db-evidence.txt
```

The runner creates a fresh private data directory and MySQL socket and starts its own server with TCP disabled. It loads the existing schema and catalog seed into `mediary_test_db`, runs the SQL in the order described below, and stops its server on exit. It retains the temporary files and prints their location to stderr. The three analytical query files are plain SELECT statements and can also be run against the test schema after loading it.

## Bulk load and integrity

[The loader](../database/ece/06_review_bulk_load.sql) derives 100 distinct title slots for each of 2,500 fixture accounts from `(37 × user_slot + 7 × offset) mod 1000`. Because 7 and 1,000 are coprime, two offsets in the 100-slot range cannot map to the same title for one account. The loader uses one set-based `INSERT … SELECT` for all review rows. It inserts supporting accounts, titles, and subtype rows in sets, uses fixed dates and deterministic hashes, and refreshes the fixture titles’ aggregates before committing.

Each run opens a fresh SQL session. A second load against the same data fills only missing fixture rows and preserves existing pairs. The runner checks that the first load inserted exactly 250,000 rows and that the second inserted zero.

| Measure | Verified result |
|---|---:|
| Synthetic review records | 250,000 |
| Accounts represented | 2,500 |
| Titles represented | 1,000 |
| Rated / unrated reviews | 159,723 / 90,277 |
| Duplicate pairs / orphan reviews | 0 / 0 |
| Invalid ratings / incompatible statuses | 0 / 0 |
| Media aggregate mismatches | 0 |
| First review insert / complete committed load | 2.866 s / 3.754 s |
| Repeat load | 0 new accounts, titles, or reviews in 0.519 s |

The [independent audit](../database/ece/12_review_dataset_audit.sql) recalculates the average from rating points divided by votes and compares it with the stored decimal. An early run exposed two one-cent mismatches. For example, `897 / 173` is just below `5.185`. Rounding the integer-input average early can first produce `5.1850` and then store `5.19`. The loader, transaction proof, and Spring JDBC aggregate query now retain decimal precision through the calculation and round once to the storage scale, producing `5.18`. The isolated API integration test covers this case.

## View and analytical results

[`v_library_activity`](../database/ece/07_library_activity_view.sql) gives one row per user and media type. It exposes completion, in-progress and planned counts, the number of ratings, the mean rating, and the most recent activity date. A library dashboard can read this summary without repeatedly joining and grouping the raw interactions. The view exposes usernames and activity summaries without account emails or password hashes. Its 7,500 rows reconciled to 250,000 entries and 159,723 ratings.

| Query | Techniques | Sample verified result |
|---|---|---|
| [Recent active reviewers](../database/ece/08_recent_reviewers.sql) | Review, user, and media joins; grouped counts; `HAVING`; `DENSE_RANK` | `ece_fixture_686` ranked first with 5 rated completions across 3 formats and a 4.60 mean. |
| [Book completion cohorts](../database/ece/09_book_completion_cohorts.sql) | Three-table join, correlated `EXISTS` for screen completion, grouping and `HAVING` | The 2024 Q1 cohort had 648 cross-format readers, 21,572 book entries, and 12,983 completions (60.18%). The four cohorts ranged from 59.33% to 60.18%. |
| [Weekly rating trends](../database/ece/10_weekly_rating_trends.sql) | Grouped weekly sums, `LAG`, and a rolling rating weighted by votes | In the week of Nov 23, Films averaged 5.62 across 421 votes, with a four-week trailing rating of 5.52. |

These queries use review and library behavior. İdil’s existing genre and custom-list curation analyses remain separate.

## Index comparison

The runner analyzes table statistics, runs each unmodified query once as a warm-up, and captures three executions with `EXPLAIN ANALYZE` per phase. It then creates the [two review indexes](../database/ece/11_review_indexes.sql), refreshes review statistics, and repeats the same queries on the same rows. The runner compares the audit results and every result set byte-for-byte. The timing is the median completion time from the top iterator in each plan, rather than client wall time.

| Query | Before → after median | Access-path change |
|---|---:|---|
| Recent active reviewers | 62.10 → 3.40 ms (18.26×) | Full scan of 250,000 reviews became a covering status/date range scan of 1,535 entries. |
| Book completion cohorts | 495.00 → 266.00 ms (1.86×) | The semijoin materialization uses a covering index scan, and the outer review access uses a covering user-key lookup. The scan still reads 250,000 index entries. |
| Weekly rating trends | 58.70 → 8.26 ms (7.11×) | Full scan of 250,000 reviews became a covering status/date range scan of 7,592 entries. |

`idx_review_status_date_media_user_rating` supports the two time-window analyses. `idx_review_user_status_media` supports user-scoped status and media lookups. Both indexes add storage and write maintenance. These timings describe the synthetic dataset and this server run.

## Transaction and constraint verification

[The SQL proof](../database/ece/13_review_transaction_proof.sql) locks one fixture title and validates the resulting state at each stage.

| Operation | Observed result |
|---|---|
| `COMMIT` | A new rating of 8 increased the count from 160 to 161 and moved the average from 5.42 to 5.43. |
| `ROLLBACK` | Clearing the rating reduced the pending count to 160 and average to 5.42. Rollback restored rating 8, 161 votes, and average 5.43. |
| Duplicate user/media pair | MySQL error 1062. |
| Review referencing a missing media row | MySQL error 1452. |
| Probe cleanup | Restored the baseline of 160 votes and average 5.42 for the title. The full dataset audit again found 250,000 rows and zero aggregate mismatches. |

## Application regression tests

The full Maven suite on a separate isolated `mediary_test_db` finished with 76 tests passed, zero failures, and zero skips. It includes aggregate precision, rollback, concurrent review writes, and the existing catalog/list benchmark tests.

## Remaining course work

The evidence package covers Ece’s review data, three queries, view, indexes, and transaction demonstrations. The remaining shared submission work is the final EER and relational diagrams, normalization rationale through BCNF, reproducible MySQL `GRANT`/`REVOKE` verification with allowed and denied actions, and the final PDF and demo evidence package. The report should document the database limit of subtype enforcement, along with application checks and İdil’s existing audits. A future account-deletion operation still needs to refresh aggregates for surviving media when reviews cascade.
