# Mediary
## BIL372 Database Systems — Final Project Report

**Authors:** Ece Karakaş and İdil Tolunay  
**Submission deadline:** December 3, 2026, 23:59 Istanbul time

## 1. Real-World Problem Definition

People who watch films and television or read books often maintain separate records of what they have finished, what they plan to start, and how they evaluated each title. Existing consumer platforms typically specialize in a single media format—for example, Letterboxd focuses on films, Goodreads focuses on books, and IMDb or Trakt focus primarily on screen titles—forcing users who follow multiple formats to split their personal libraries, ratings, and curated lists across disconnected services. A catalog describes a title once, whereas completion status, ratings, reviews, and collection membership depend on an individual user. Storing these different kinds of information together in a flat record would duplicate catalog details and make updates difficult to keep consistent.

Mediary provides a shared catalog for films, television shows, and books within a single relational schema. Users can browse the unified catalog, maintain a personal library across formats, publish eligible written reviews, and place mixed-format titles into custom lists. Administrators maintain the shared catalog. The database separates title metadata from user interactions and list membership. This structure supports both transactional work, such as updating a rating atomically, and analytical work, such as comparing activity across media types.

## 2. Requirements Analysis

### 2.1 Actors and application scope

**Table 1.** Application actors and supported operations.

| Actor | Supported operations |
|---|---|
| Guest | Browse and filter the catalog, examine title details and community reviews from the catalog, register, and sign in. |
| Standard user | Record a media interaction with a consumption status and optional rating or review. View and filter personal library entries, edit or delete owned entries, and manage owned custom lists and their memberships. |
| Application Admin | Perform Standard-user operations and create, update, or delete catalog entries and their type-specific details. |

The project covers catalog maintenance, user interaction tracking, collection curation, and SQL analysis. Streaming, external catalog synchronization, and messaging are outside the project scope.

*Repository references:* `README.md`, `docs/MASTER_ROADMAP.md`, `docs/API_CONTRACT.md`.

### 2.2 Business and integrity rules

1. An account has a unique username and email address. Self-registration creates a Standard account. Application authorization uses server-side session identity, and password hashes are stored using BCrypt.
2. A catalog item is a film, television show, or book. Its type determines the required subtype details. Catalog creation writes the base row and its matching subtype together.
3. A user can record at most one interaction per title. Its status is required, and its integer rating is optional and lies between 1 and 10 when present. Planned reading applies to books, and planned viewing applies to films and television. The owner controls editing and deletion.
4. A public review is a nonblank written comment associated with a finished or in-progress interaction. A rating without eligible text still contributes to the title aggregate. The personal library includes the current user's interactions, with optional filtering by status.
5. Every custom list has one owner. A title can appear once in a given list and may appear in multiple lists. List and membership operations are restricted to the list owner.
6. Review changes and their effect on the stored rating mean and vote count must commit together. Database privileges for the runtime connection and evidence roles are managed independently from application account roles.

*Repository references:* `database/01_schema.sql`, `src/main/java/com/mediary/user/AuthController.java`, `src/main/java/com/mediary/review/ReviewService.java`, `src/main/java/com/mediary/review/ReviewRepository.java`, `src/main/java/com/mediary/customlist/CustomListService.java`.

## 3. Conceptual Design (EER)

The EER model distinguishes catalog entities, application users, interactions, and memberships. `APP_USER` owns zero or more `CUSTOM_LIST` entities and records zero or more `REVIEW` interactions. Each list has precisely one owner. Every review has one author and concerns one `MEDIA` entity. A media entity can receive zero or more reviews. The review entity resolves the user–media many-to-many relationship and stores status, rating, text, and creation time. My Library projects the user's reviews and associated titles.

`LIST_ITEM` resolves the list–media many-to-many relationship and records when the title was added. A list may be empty and a title may belong to no lists. Every membership requires one list and one title. The pair of parent identifiers forms the entire membership key, making `LIST_ITEM` an identification-dependent associative entity. Reviews and lists are existence-dependent through foreign keys and have their own primary identifiers.

### 3.1 Conceptual specialization and enforcement

`MEDIA` is a supertype. `MOVIE`, `TV_SHOW`, and `BOOK` inherit its identity and carry type-specific attributes. The intended specialization is **total, disjoint, and discriminator-consistent**. Every catalog item must belong to one subtype, can belong to at most one, and must belong to the subtype named by `media_type`.

The required `media_type` enum establishes the discriminator domain. Each subtype's shared primary and foreign key establishes mandatory subtype-to-parent participation and permits at most one child in that subtype table. Across all three subtype tables, MySQL still permits a base row with no subtype, overlapping subtype rows, or a subtype inconsistent with the discriminator. The Java admin service inserts the matching subtype in the same transaction as the base row and rejects changes to an existing title's type. On update it can insert a missing matching subtype. The separate SQL integrity audits detect incomplete, overlapping, and mismatched specialization. İdil's catalog fixture returned zero violations in all three audits.

![Conceptual EER model. Every media instance belongs to exactly one matching subtype in the conceptual model. The diagram note distinguishes this total and disjoint rule from the per-table SQL foreign-key and uniqueness constraints.](design/figures/mediary_eer.svg)

**Figure 1.** Conceptual EER model. Every media instance belongs to exactly one matching subtype in the conceptual model. The diagram note distinguishes this total and disjoint rule from the per-table SQL foreign-key and uniqueness constraints.

*Repository references:* `docs/design/mediary_eer.mmd`, `docs/design/EER_EXPLANATION.md`, `src/main/java/com/mediary/admin/AdminMediaService.java`, `database/04_idil_view_and_analytics.sql`, `docs/IDIL_DB_EVIDENCE.md`.

## 4. Logical Design and Relational Schema

The application schema comprises eight InnoDB tables and 39 attributes. Each primary key identifies stored rows. The alternate keys on `app_user` and `review` add independent identification rules.

**Table 2.** Base relations, primary keys, alternate keys, foreign keys, and other attributes.

| Relation | Primary key | Alternate candidate keys | Foreign keys | Other attributes |
|---|---|---|---|---|
| `app_user` | `user_id` | `username`, `email`, independently | None | `password_hash`, `role`, `registration_date` |
| `media` | `media_id` | None | None | `title`, `release_year`, `genre`, `summary`, `average_rating`, `total_vote_count`, `media_type` |
| `movie` | `media_id` | None | `media_id → media` | `duration_minutes`, `director` |
| `tv_show` | `media_id` | None | `media_id → media` | `season_count`, `episode_count` |
| `book` | `media_id` | None | `media_id → media` | `page_count`, `author`, `publisher` |
| `review` | `review_id` | `(user_id, media_id)` | `user_id → app_user`, `media_id → media` | `rating`, `review_text`, `status`, `created_at` |
| `custom_list` | `list_id` | None | `user_id → app_user` | `list_name`, `description`, `created_at` |
| `list_item` | `(list_id, media_id)` | None | `list_id → custom_list`, `media_id → media` | `added_at` |

All eight foreign keys declare `ON DELETE CASCADE` and `ON UPDATE CASCADE` [1]. Deleting a list removes its memberships. Deleting a title removes its subtype, reviews, and memberships while preserving list headers. Deleting an account removes its reviews and lists, with list memberships removed transitively. The effect on surviving titles' aggregate values requires separate maintenance.

![Relational schema. The eight relations show their stored attributes and keys. Each individual subtype relationship permits zero or one child in SQL, as distinct from the across-subtype rule in Figure 1.](design/figures/mediary_relational.svg)

**Figure 2.** Relational schema. The eight relations show their stored attributes and keys. Each individual subtype relationship permits zero or one child in SQL, as distinct from the across-subtype rule in Figure 1.

*Repository references:* `docs/design/mediary_relational.mmd`, `docs/design/RELATIONAL_MODEL.md`, `database/01_schema.sql`.

### 4.1 Normalization through BCNF

The analysis uses dependencies implied by the declared keys and current business rules. In **1NF**, the attributes have scalar domains. Repeating groups such as lists of titles are represented by membership rows. Optional fields represent absence of an attribute value and do not form part of any candidate key.

In **2NF**, the relevant composite keys are the review's alternate `(user_id, media_id)` key and the list membership's `(list_id, media_id)` primary key. An interaction's rating, status, text, and timestamp depend on the full user–media pair. A membership timestamp depends on the full list–media pair. Each remaining candidate key is a single attribute.

**Table 3.** Minimal determinants of nontrivial functional dependencies.

| Relation | Minimal determinants of nontrivial FDs |
|---|---|
| `app_user` | `user_id`, `username`, and `email` each determine the remaining row. |
| `media` | `media_id` determines title metadata, the discriminator, and stored aggregates. |
| `movie`, `tv_show`, `book` | In each relation, `media_id` determines the subtype attributes. |
| `review` | `review_id` and the user–media pair each determine the remaining interaction attributes. |
| `custom_list` | `list_id` determines the owner, name, description, and creation time. |
| `list_item` | The list–media pair determines `added_at`. |

For the documented FD basis, no non-key attribute introduces a transitive dependency. Every determinant of a nontrivial FD is a superkey, so all eight base relations satisfy **3NF and BCNF under the stated domains and dependencies**. A foreign key is an inclusion constraint and does not by itself establish an additional FD within a child relation.

The stored `media.average_rating` and `media.total_vote_count` are **intentional cross-relation denormalization**. Their values replicate a summary obtainable from reviews, enabling display, filtering, and sorting without aggregating reviews for every catalog read. Within `media`, both still depend on `media_id`, so this redundancy does not violate the within-relation BCNF analysis. It creates a synchronization obligation for every change to the underlying ratings.

*Repository references:* `docs/design/NORMALIZATION.md`, `src/main/java/com/mediary/media/MediaRepository.java`.

## 5. Database Implementation

### 5.1 Technology, DBMS selection, and environment

The application targets Java 17 and uses Spring Boot 3.5.16, Spring MVC, Spring JDBC, Spring Security, Thymeleaf, Bootstrap, and MySQL Connector/J. Maven manages dependencies and automated tests.

**Chosen DBMS:** The project uses **MySQL Community Server 8.0** with the **InnoDB** storage engine (`mediary_db`). MySQL 8.0 with InnoDB was selected because it provides ACID-compliant transactions with row-level locking (`SELECT ... FOR UPDATE`), enforces declarative `FOREIGN KEY` referential actions (`ON DELETE/UPDATE CASCADE`) and `CHECK` constraints, supports modern SQL analytical features (Common Table Expressions and window functions such as `DENSE_RANK` and `LAG`), provides native `EXPLAIN ANALYZE` execution-plan instrumentation for cost and timing verification [4], and supports database-level role management (`CREATE ROLE`, `GRANT`, `REVOKE`) [5].

The local runtime account is `mediary_user`, with its password supplied through `MEDIARY_DB_PASSWORD`. The setup guide specifies database creation, schema loading, sample data, account provisioning, and the registration and promotion workflow for a demo administrator.

**Table 4.** Software and hardware environments for the recorded database experiments.

| Recorded evidence | Environment |
|---|---|
| Ece's review dataset, query plans, and transaction results | MySQL Community Server 8.0.46 on Linux (x86_64) in isolated `mediary_test_db`. |
| İdil's catalog and curation measurements | Windows 11, Java 21.0.10 targeting Java 17 bytecode, Maven 3.9.16, and MySQL Community Server 8.0.45. Hardware: AMD Ryzen 7 8845HS (8 cores, Radeon 780M), 32 GB RAM, 1 TB SSD. |
| MySQL privilege demonstration | MySQL 8.0.46 on a disposable Linux instance with a private Unix socket and TCP disabled. |

*Repository references:* `pom.xml`, `docs/SETUP.md`, `docs/ECE_DB_EVIDENCE.md`, `docs/IDIL_DB_EVIDENCE.md`, `docs/MYSQL_PRIVILEGE_EVIDENCE.md`.

### 5.2 JDBC architecture

The browser renders Thymeleaf pages and calls JSON endpoints using same-origin requests. Spring MVC controllers translate HTTP inputs and responses. Services validate business rules, check ownership against the session identity, and define transaction boundaries. Repositories execute SQL using Spring JDBC `JdbcTemplate` [2] and Connector/J through the configured datasource. Query values are bound as parameters, and the catalog resolves sort options through a fixed allowlist. Spring Security provides sessions, CSRF protection [3], and route authorization. This separates presentation, business logic, and data access while retaining explicit SQL for the relational operations.

![Application architecture. Requests pass through Spring Security and MVC to services and repositories. The service layer defines transaction boundaries for review and catalog writes, and the datasource connects to MySQL through Connector/J.](design/figures/mediary_architecture.svg)

**Figure 3.** Application architecture. Requests pass through Spring Security and MVC to services and repositories. The service layer defines transaction boundaries for review and catalog writes, and the datasource connects to MySQL through Connector/J.

*Repository references:* `docs/design/mediary_architecture.mmd`, `src/main/java/com/mediary/media/MediaRepository.java`, `src/main/java/com/mediary/review/ReviewService.java`, `src/main/java/com/mediary/config/SecurityConfig.java`.

### 5.3 Tables and constraints

The DDL (reproduced in full in **Appendix A.1**) uses unsigned integer identifiers, required foreign keys, explicit enums, and `DATETIME` creation defaults. `review.rating` is nullable and has a 1–10 check when present. The stored media mean is `DECIMAL(4,2)`, constrained to 0–10. Subtype checks require positive duration, season count, episode count, and page count. Username and email are independently unique. The review pair and list-membership pair prevent duplicates. Titles and list names may repeat.

MySQL enforces the declared keys, column domains, and referential actions. Java handles authenticated ownership, status compatibility by media type, and transactional subtype creation. The catalog evidence records MySQL rejecting an average of 11, a duplicate membership key, and an invalid membership FK. A combined negative subtype case used an invalid duration and invalid parent, so it does not isolate which constraint fired. The review evidence independently demonstrates a duplicate review pair and a missing media parent.

*Repository references:* `database/01_schema.sql`, `docs/IDIL_DB_EVIDENCE.md`, `database/ece/13_review_transaction_proof.sql`.

### 5.4 SQL views

Both view definitions are included in **Appendix A.2**.

**Table 5.** SQL views and their verified outputs.

| View | Definition and purpose | Evidence |
|---|---|---|
| `v_media_catalog_enriched` | Joins `media` to all three subtype tables and to a grouped list-membership count. It exposes common metadata and type-specific attributes alongside the number of list appearances, with zero for titles that appear in no lists. | The catalog benchmark verifies that the view returns catalog rows ordered by list appearances (`database/04_idil_view_and_analytics.sql`, `MediaListBatchLoaderTest`). |
| `v_library_activity` | Groups review interactions by user and media type. It returns total entries, finished/in-progress/planned counts, number of ratings, mean rating, and most recent activity. It supports a library activity summary without exposing emails or password hashes. | The isolated run returned **7,500** groups totaling **250,000** entries and **159,723** non-null ratings (`database/ece/07_library_activity_view.sql`, `docs/ECE_DB_EXPLAIN_ANALYZE.txt`). |

### 5.5 Data loading

The recorded review evidence run generated 100 distinct media slots for each of 2,500 synthetic users, using the mapping `(37 × user_slot + 7 × offset) mod 1000` for offsets 0 through 99. Since 7 and 1,000 are coprime, two of these offsets cannot select the same media slot for one user. The loader inserts the 250,000 interactions with a set-based `INSERT … SELECT`, uses deterministic hashes and dates, and refreshes the relevant title aggregates before commit.

**Table 6.** Review fixture size, load times, and integrity checks.

| Review workload measure | Recorded result |
|---|---:|
| Review rows inserted and verified | 250,000 |
| Users and reviewed titles | 2,500 users and 1,000 titles |
| Rated and unrated interactions | 159,723 rated and 90,277 unrated |
| Duplicate pairs, orphan reviews, invalid ratings, and incompatible statuses | 0 in each category |
| Stored aggregate mismatches | 0 |
| Review insertion time | 2,866.412 ms |
| Total first-load time through commit | 3,753.955 ms |
| Repeat run | 0 new users, media rows, or reviews in 518.884 ms |

İdil's distinct JDBC benchmark fixture uses `PreparedStatement.addBatch()` and `executeBatch()` with batches of 500. It inserted 3,000 media rows, 3,000 corresponding subtype rows, 150 accounts, 1,500 custom lists, and 15,000 memberships — a verified total of **22,650 inserted rows** in **3,819 ms** (~5,931 rows/sec). Its catalog scores and list activity are synthetic inputs for curation analysis. The review-integrity audit used Ece's separate fixture, whose stored aggregates were calculated from its review rows.

*Repository references:* `database/ece/06_review_bulk_load.sql`, `database/ece/12_review_dataset_audit.sql`, `docs/ECE_DB_EXPLAIN_ANALYZE.txt`, `docs/IDIL_DB_EVIDENCE.md`, `src/test/java/com/mediary/media/MediaListBatchLoaderTest.java`.

### 5.6 Secondary indexes

All five `CREATE INDEX` statements are listed in **Appendix A.3**.

**Table 7.** Secondary indexes and their intended access paths.

| Index | Indexed columns | Purpose |
|---|---|---|
| `idx_media_type_genre_year_rating` | `media(media_type, genre, release_year, average_rating)` | Narrow catalog scans with type and genre equalities and year and rating limits. |
| `idx_list_item_media_list` | `list_item(media_id, list_id)` | Support reverse membership lookup beginning with a title. |
| `idx_custom_list_user_created` | `custom_list(user_id, created_at)` | Support reading an owner's lists in creation-time order. |
| `idx_review_status_date_media_user_rating` | `review(status, created_at, media_id, user_id, rating)` | Cover date-window queries filtered by review status. |
| `idx_review_user_status_media` | `review(user_id, status, media_id)` | Support user-scoped review access and the completion cohort query. |

The secondary indexes are non-unique and leave the logical keys and constraints unchanged. They add storage and index-maintenance work on writes. The catalog/list and review evidence scripts specify where each index is applied.

*Repository references:* `database/05_idil_catalog_list_indexes.sql`, `database/ece/11_review_indexes.sql`.

### 5.7 Five analytical SQL queries

The full SQL text of all five non-trivial analytical queries is provided in **Appendix A.4**. Together they exercise multi-table `JOIN`s (3–5 tables), correlated subqueries and `EXISTS`, `GROUP BY` / `HAVING`, CTEs, and window functions (`DENSE_RANK`, `LAG`, and trailing `SUM ... OVER` windows).

**Table 8.** Analytical query methods and recorded results.

| Query | Question and SQL technique | Recorded example |
|---|---|---|
| **1. Genre and media-type leaderboard** | Groups media, subtype, and membership data across 5 tables by type and genre. `HAVING` requires at least five distinct titles. `DENSE_RANK` ranks genres within each media type by average score and list inclusions. Because the aggregation follows a membership join, frequently listed titles can have greater weight in the average. | Documentary ranked first among film genres, with **54 titles**, a **7.93** average, and **246** list inclusions. |
| **2. Most-curated above-average titles** | Joins media, memberships, lists, and owners (4 tables). A correlated subquery compares each title's stored rating with the mean of positive title averages in its type. `HAVING` requires at least three distinct curators. | The leading record, **Shattered Signal #71**, had a **9.67** rating and appeared in **27** lists owned by **27** distinct curators. |
| **3. Recent active reviewers** | Joins reviews, users, and titles (3 tables) for November 15–21, 2026 inside a CTE. It counts rated completions and distinct formats per user, excludes users with fewer than two completions (`HAVING`), and ranks with `DENSE_RANK`. | `ece_fixture_686` ranked first with **5** rated completions across **3** formats and a **4.60** mean rating. |
| **4. Book completion by registration cohort** | Groups book interactions by registration quarter across 3 tables. A correlated `EXISTS` requires the user to have finished a film or television title. The completion rate is the fraction of selected book entries marked finished. `HAVING` requires at least 30 distinct readers per cohort. | In 2024 Q1, **648** readers completed **12,983 / 21,572** book entries (**60.18%**). Q2, Q3, and Q4 rates were **59.33%**, **59.45%**, and **60.00%**. |
| **5. Weekly rating trends** | Groups finished, rated interactions by media type and week inside a CTE. `LAG` compares each week's mean with the previous observed week. The trailing window divides the sum of rating points by the sum of votes across up to four weeks, weighting weeks by their vote counts. | For the week of November 23, films received **421** votes with a mean of **5.62** and a four-week weighted mean of **5.52**. |

The catalog examples come from İdil's fixture, and the review examples come from Ece's fixture. These results demonstrate the analytical operations on controlled synthetic data. Estimating real audience preferences would require observed user data and a different sampling design.

*Repository references:* `database/04_idil_view_and_analytics.sql`, `docs/IDIL_DB_EVIDENCE.md`, `database/ece/08_recent_reviewers.sql`, `database/ece/09_book_completion_cohorts.sql`, `database/ece/10_weekly_rating_trends.sql`, `docs/ECE_DB_EXPLAIN_ANALYZE.txt`.

### 5.8 Execution plans, query cost analysis, and performance comparison

MySQL reports both optimizer cost estimates (`cost=...`) and measured iterator times in milliseconds in `EXPLAIN ANALYZE` output [4]. Ece's runner warmed each query once and captured three executions before and after the review indexes were added. Each execution time in the Ece rows below is the median completion time of the plan's top iterator, while the reported optimizer cost is taken from the main join/scan pipeline inside the query plan (the outer CTE/window wrappers report only small fixed temporary-table scan costs). The same 250,000 review rows were used in both phases, and all three query result sets compared equal. İdil's timings and costs are recorded measurements from a separate catalog/list fixture of 3,003 titles and 15,000 memberships. The indexed catalog time of 0.055 ms rounds the raw iterator completion time of 0.0552 ms.

**Table 9.** Recorded before-and-after optimizer costs, execution times, and observed plan changes.

| Workload | Cost Before | Cost After | Before (ms) | After (ms) | Observed plan change |
|---|---:|---:|---:|---:|---|
| Catalog filtered browse | 307 | 14.7 | 2.41 | 0.055 | Full media table scan (3,003 rows) changed to index range scan on `idx_media_type_genre_year_rating` (20.9× lower cost, 43.6× faster). |
| List curation join | 4,261 | 193 | 2.19 | 0.354 | Media table scan changed to indexed media access plus covering lookup on `idx_list_item_media_list` (22.1× lower cost, 6.2× faster). |
| Recent active reviewers | 29,510 *(scan: 25,153)* | 1,281 *(scan: 314)* | 62.10 | 3.40 | 250,000-row review table scan changed to covering status/date range scan of 1,535 entries (23.0× lower join cost, 18.3× faster). |
| Book completion by cohort | 498e+6 | 154,106 | 495.00 | 266.00 | Semijoin materialization and user-key lookups used covering index access on `idx_review_user_status_media`; one scan still visited 250,000 index entries (1.86× faster). |
| Weekly rating trends | 27,332 *(scan: 25,153)* | 7,250 *(scan: 2,849)* | 58.70 | 8.26 | 250,000-row review table scan changed to covering status/date range scan of 7,592 entries (3.8× lower join cost, 7.1× faster). |

Representative raw `EXPLAIN ANALYZE` excerpts confirm the transition from full table scans to index range scans:

```text
-- Catalog Filtered Browse (BEFORE INDEX)
-> Limit: 50 row(s)  (cost=307 rows=50) (actual time=2.41..2.41 rows=12 loops=1)
    -> Sort: media.average_rating DESC  (cost=307 rows=3004) (actual time=2.41..2.41 rows=12 loops=1)
        -> Filter: ((media.media_type = 'Movie') and (media.genre = 'Sci-Fi') and (media.release_year >= 2000) and (media.average_rating >= 7.00))
            -> Table scan on media  (cost=307 rows=3004) (actual time=0.155..2.1 rows=3003 loops=1)

-- Catalog Filtered Browse (AFTER INDEX)
-> Limit: 50 row(s)  (cost=14.7 rows=32) (actual time=0.054..0.0552 rows=12 loops=1)
    -> Sort: media.average_rating DESC  (cost=14.7 rows=32) (actual time=0.0531..0.0533 rows=12 loops=1)
        -> Index range scan on media using idx_media_type_genre_year_rating over (media_type = 'Movie' AND genre = 'Sci-Fi' AND 2000 <= release_year AND 7.00 <= average_rating)
           (cost=14.7 rows=32) (actual time=0.0227..0.0405 rows=12 loops=1)

-- Recent Active Reviewers inner scan (BEFORE vs. AFTER INDEX, 250,000 review rows)
BEFORE: -> Table scan on r  (cost=25153 rows=249042) (actual time=0.497..41.8 rows=250000 loops=1)
AFTER:  -> Covering index range scan on r using idx_review_status_date_media_user_rating
           over (status = 'Finished' AND '2026-11-15 00:00:00' <= created_at < '2026-11-22 00:00:00')
           (cost=314 rows=1535) (actual time=0.0538..0.309 rows=1535 loops=1)
```

The access-path changes explain the larger reductions in the selective date-window and catalog queries. The cohort query processes a broader population, which limits the wall-time gain even when covering indexes eliminate base-row lookups and sharply lower estimated optimizer cost. The timings are local to each fixture, MySQL version, and measurement protocol. They measure SQL execution in the recorded environment; a deployment latency benchmark would require separate end-to-end measurements.

*Repository references:* `docs/IDIL_DB_EVIDENCE.md`, `docs/ECE_DB_EVIDENCE.md`, `docs/ECE_DB_EXPLAIN_ANALYZE.txt`.

### 5.9 Transactions

The admin service creates a media row and its matching subtype within one Spring transaction (`@Transactional`). The integration test injects a subtype insert failure and checks that no orphan base row remains. Review writes use a `READ_COMMITTED` transaction and lock the media row with `SELECT … FOR UPDATE` before changing the interaction. Updating or deleting an existing review also checks its owner. The write then recalculates `COUNT(rating)` and the mean of non-null ratings before commit. Representative SQL transaction proof blocks are included in **Appendix A.5**.

The loader and application compute averages using decimal-cast ratings and round at the stored two-decimal scale. An earlier audit identified two double-rounding discrepancies. For instance, `897 / 173` is just below `5.185` and correctly stores as `5.18`. An intermediate value of `5.1850` would have yielded `5.19`. Preserving precision until the final conversion resolved the discrepancies, and an integration test verifies this boundary.

**Table 10.** Transaction and constraint verification results.

| SQL proof step | Actual result |
|---|---|
| `COMMIT` a rating of 8 | Vote count increased from 160 to 161 and the stored mean changed from 5.42 to 5.43. |
| Stage removal of the rating, then `ROLLBACK` | The staged values were 160 votes and 5.42. Rollback restored rating 8, 161 votes, and 5.43. |
| Attempt duplicate user/media pair | MySQL rejected it with error 1062. |
| Attempt review referencing missing media | MySQL rejected it with error 1452. |
| Remove the transaction probe | The title returned to 160 votes and 5.42. The full fixture again contained 250,000 reviews with zero aggregate mismatches. |

*Repository references:* `src/test/java/com/mediary/admin/AdminMediaIntegrationTest.java`, `src/main/java/com/mediary/review/ReviewService.java`, `src/test/java/com/mediary/review/ReviewDatabaseIntegrationTest.java`, `docs/ECE_DB_EXPLAIN_ANALYZE.txt`.

### 5.10 Database privileges and `GRANT`/`REVOKE`

Mediary authorizes Standard and Admin users within the application using `app_user.role`. Independently, MySQL roles group database-level privileges and allow grants on a role to be revised centrally [5]. The privilege SQL statements are listed in **Appendix A.6**. The experiment used separate reader and editor roles on a probe table in isolated `mediary_test_db`. The runner used freshly generated credentials and a private socket with TCP disabled.

**Table 11.** Observed permissions in the MySQL privilege experiment.

| Profile or event | Actual result |
|---|---|
| Reader before the additional grant | `SELECT` succeeded. `INSERT` and `UPDATE` were denied. |
| Editor | `INSERT` and `UPDATE` succeeded. `DELETE` was denied. |
| Reader after `GRANT UPDATE` | The update succeeded, and a readback confirmed the changed value. |
| Reader after `REVOKE UPDATE` | The update was denied again. The reader still had `SELECT`, and the editor retained `UPDATE`. |
| Runtime account under the mapped fresh setup | Read all three seed titles and performed fixture DML. `CREATE TABLE` was denied. |

The denied operations returned MySQL error **1142** and SQLSTATE **42000**. `SHOW GRANTS` and readback results establish the permission changes, rather than relying solely on the commands having executed. The application integration test separately promoted a registered account, signed in again, and verified an Admin session could open Admin Studio.

*Repository references:* `docs/MYSQL_PRIVILEGE_EVIDENCE.md`, `docs/MYSQL_PRIVILEGE_TRANSCRIPT.txt`, `src/test/java/com/mediary/user/AuthNavigationIntegrationTest.java`.

## 6. Application Demonstration

### 6.1 Demonstration sequence

**Table 12.** Application demonstration sequence and expected observations.

| Step | Demonstration action | Expected observation |
|---|---|---|
| 1. Browse as a guest | Open the catalog, search for a title, apply a filter, and open its details. | Common metadata, type-specific fields, rating summary, and community reviews appear. |
| 2. Register and sign in | Register a Standard account, follow the sign-in redirect, and authenticate. | The confirmation appears on the sign-in page, and the authenticated navigation exposes My Library and My Lists. |
| 3. Review and track a title | Add an interaction, select a status and 1–10-star rating, and write a comment. Save it and inspect the resulting title detail. | The entry returns to view mode, and the detail view refreshes public reviews and rating totals. |
| 4. Edit My Library and curate a list | Filter the library, edit a saved entry, and create a list with a title. | The owner can change or clear an optional rating and manage membership without duplicate list entries. |
| 5. Admin Studio | Sign in with the provisioned demo Admin. Create, edit, and delete a disposable title with subtype details. | The admin workflow performs catalog CRUD, while API security denies Standard-user writes. |
| 6. Database evidence | Run the isolated review and privilege scripts or the persistent live demo stack (`mediary_demo_db`). | Console/DBeaver output shows the 250K load, 5 analytical queries, indexed vs. unindexed `EXPLAIN ANALYZE` plans, transaction `COMMIT`/`ROLLBACK`, and privilege state changes. |

![Guest catalog with media-type tabs, filter and search controls, and three media cards](screenshots/catalog.png)

**Figure 4.** Media catalog as displayed to a guest. The page shows search and filter controls, cards for a television series, a book, and a film, and the aggregate rating displayed on the film card.

![Create account screen with username, email, and password validation hints](screenshots/create_account.png)

**Figure 5(a).** Account registration screen. Self-registration validates username, email, and password length and provisions a Standard user account backed by BCrypt password hashing.

![Sign in screen for authenticated session login](screenshots/sign_in.png)

**Figure 5(b).** Account sign-in screen. Successful authentication establishes a server-side session and enables My Library and My Lists navigation.

![Dune detail page showing a saved 9/10 rating, review text, and the corresponding community review](screenshots/dune_review.png)

**Figure 6(a).** Saved review on the *Dune* detail page. The library entry displays its In Progress status, saved 9/10 rating, and review text in read-only mode. The title summary shows an aggregate rating of 9.00/10 from one rating, and the review also appears in the community feed.

![Dune review editor showing the selected 9/10 rating, status, review text, and editing controls](screenshots/review_editor.png)

**Figure 6(b).** Review editor for the saved *Dune* entry. The form displays the current status, optional review text, and a 10-star control with 9/10 selected. The user can clear the rating, save changes, or cancel the edit.

![My Library showing the status filter set to All statuses and an expanded Dune entry](screenshots/my_library.png)

**Figure 6(c).** My Library with the status filter set to All statuses. The page lists titles with different consumption statuses and displays the selected *Dune* entry in read-only mode.

![Custom Lists page with a selected list containing two titles and controls for managing membership](screenshots/my_list.png)

**Figure 7(a).** Custom Lists. The selected list contains a film and a book. The interface provides controls for adding catalog titles and removing existing members.

![Admin Catalog Studio showing a movie creation form and the catalog management table](screenshots/admin_page.png)

**Figure 7(b).** Admin Catalog Studio. The movie creation form shows subtype-specific fields, and the catalog table provides edit and delete controls.

### 6.2 Recorded checks and reproduction

The recorded isolated Maven run passed **76 tests with zero failures and zero skips**. Documented coverage includes authentication, session and role checks, input validation, catalog and list operations, review ownership, duplicate handling, rollback, concurrent review creation, and rating precision. The repository also includes JavaScript tests for auth transitions and review editor states. Figures 4–7 document interface states captured during the project team's browser checks.

Run the automated evidence runners from the project root on Linux/macOS (or Git Bash on Windows) with the documented local MySQL 8 dependencies. Each evidence runner uses a disposable test instance; on Windows, the Spring/JDBC test suite can also be executed directly via `mvn test` against a configured local database.

```bash
bash scripts/test-with-mysql.sh
bash scripts/run-ece-db-evidence.sh > /tmp/mediary-review-evidence.txt
bash scripts/run-mysql-privilege-evidence.sh > /tmp/mediary-privilege-evidence.txt
```

For live presentation alongside DBeaver without touching the port 8080 development instance, the repository also provides a dedicated large-scale live demo launcher (`scripts/setup-live-demo.sh` and `scripts/run-demo-app.sh`, documented in `docs/LIVE_DATABASE_DEMO.md`) that runs a persistent `mediary_demo_db` instance on `127.0.0.1:33318` (250,000 reviews and 1,500 custom lists) and serves the web application on `http://127.0.0.1:8081/`.

*Repository references:* `docs/SETUP.md`, `docs/LIVE_DATABASE_DEMO.md`, `docs/ECE_DB_EVIDENCE.md`, `docs/IDIL_DB_EVIDENCE.md`, `src/test/js/auth.test.js`, `src/test/js/review-rating.test.js`.

### 6.3 Team contributions

**Table 13.** Project contributions by developer.

| Developer | Contribution |
|---|---|
| **Ece Karakaş** | Authentication and session flows, Reviews and Ratings, public reviews, My Library, and transactional review aggregate maintenance. Review fixtures, the three review analytics queries, library activity view, review indexes and plans, and review transaction proof. Fresh-clone setup corrections, live demo stack, and the isolated MySQL privilege demonstration. |
| **İdil Tolunay** | Media catalog, search and filtering, type-specific detail pages, transactional Admin media CRUD, and Custom Lists. Catalog and list batch fixtures, two curation queries, the enriched catalog view, catalog/list indexes and plans, and subtype integrity audits. |
| **Shared work** | Schema and API alignment, relational design and normalization documentation, cross-module testing, and preparation of the final report and demonstration. |

*Repository references:* `docs/TEAM_SPLIT.md`, `PROJECT_TRACKER.md`, `docs/ECE_DB_EVIDENCE.md`, `docs/IDIL_DB_EVIDENCE.md`.

## 7. Conclusion

Mediary combines a typed catalog with user interaction tracking and custom collections using eight base relations. The logical analysis establishes BCNF under the documented dependencies and identifies stored media aggregates as intentional cross-relation redundancy. The experimental work demonstrates deterministic insertion of 250,000 reviews, two views, five analytical queries, index-dependent changes in optimizer cost and query execution plans, transaction boundaries, and changes to database-level permissions. The separate fixtures give a clear basis for interpreting review and curation workloads.

The design has two material enforcement boundaries. Total and disjoint specialization relies on the application write path and SQL audits beyond the individual MySQL foreign keys. Deleting an account directly can cascade reviews while leaving stale aggregates on surviving titles. A controlled deletion transaction that recalculates affected titles would address that maintenance obligation. MySQL foreign-key cascades do not fire triggers on the cascaded rows [1], so a trigger on `review` alone would leave the account-deletion case uncovered. The performance evidence is limited to synthetic fixtures and the recorded MySQL runs. A future combined benchmark would need consistent rating data across both fixture sets.

The design and SQL evidence can be reproduced without changing the development database.

## 8. References and Project Artifacts

### 8.1 External references

1. Oracle. (n.d.). [FOREIGN KEY constraints](https://dev.mysql.com/doc/refman/8.0/en/create-table-foreign-keys.html). *MySQL 8.0 Reference Manual*. Accessed December 1, 2026.
2. Spring Team. (n.d.). [JdbcTemplate](https://docs.spring.io/spring-framework/docs/6.2.x/javadoc-api/org/springframework/jdbc/core/JdbcTemplate.html). *Spring Framework 6.2 API Reference*. Accessed December 1, 2026.
3. Spring Team. (n.d.). [Cross Site Request Forgery (CSRF)](https://docs.spring.io/spring-security/reference/6.5/servlet/exploits/csrf.html). *Spring Security 6.5 Reference*. Accessed December 1, 2026.
4. Oracle. (n.d.). [EXPLAIN statement](https://dev.mysql.com/doc/refman/8.0/en/explain.html). *MySQL 8.0 Reference Manual*. Accessed December 1, 2026.
5. Oracle. (n.d.). [Using roles](https://dev.mysql.com/doc/refman/8.0/en/roles.html). *MySQL 8.0 Reference Manual*. Accessed December 1, 2026.

### 8.2 Electronic submission artifacts (repository files)

- **Planning & contracts:** `README.md`, `docs/MASTER_ROADMAP.md`, `docs/TEAM_SPLIT.md`, `PROJECT_TRACKER.md`, `docs/API_CONTRACT.md`, `docs/SETUP.md`, `docs/LIVE_DATABASE_DEMO.md`.
- **Schema & design:** `database/01_schema.sql`, `database/02_sample_data.sql`, `database/03_app_account.sql`, `docs/design/EER_EXPLANATION.md`, `docs/design/RELATIONAL_MODEL.md`, `docs/design/NORMALIZATION.md`, `docs/design/mediary_eer.mmd`, `docs/design/mediary_relational.mmd`, `docs/design/mediary_architecture.mmd`.
- **SQL views, analytics, indexes, bulk loaders & proofs:** `database/04_idil_view_and_analytics.sql`, `database/05_idil_catalog_list_indexes.sql`, `database/ece/06_review_bulk_load.sql` through `database/ece/13_review_transaction_proof.sql`, `database/privileges/01_profiles.sql` through `04_cleanup.sql`.
- **Recorded evidence & transcripts:** `docs/ECE_DB_EVIDENCE.md`, `docs/ECE_DB_EXPLAIN_ANALYZE.txt`, `docs/IDIL_DB_EVIDENCE.md`, `docs/MYSQL_PRIVILEGE_EVIDENCE.md`, `docs/MYSQL_PRIVILEGE_TRANSCRIPT.txt`.
- **Application & automated tests:** `pom.xml`, `src/main/`, `src/test/`, `scripts/`.

---

## Appendix A. Core SQL Implementation

### A.1 Base table DDL (`database/01_schema.sql`)

```sql
CREATE TABLE IF NOT EXISTS app_user (
  user_id BIGINT UNSIGNED AUTO_INCREMENT PRIMARY KEY,
  username VARCHAR(50) NOT NULL UNIQUE,
  email VARCHAR(255) NOT NULL UNIQUE,
  password_hash VARCHAR(255) NOT NULL,
  role ENUM('Admin','Standard') NOT NULL DEFAULT 'Standard',
  registration_date DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS media (
  media_id BIGINT UNSIGNED AUTO_INCREMENT PRIMARY KEY,
  title VARCHAR(255) NOT NULL,
  release_year SMALLINT UNSIGNED,
  genre VARCHAR(80),
  summary TEXT,
  average_rating DECIMAL(4,2) NOT NULL DEFAULT 0.00,
  total_vote_count INT UNSIGNED NOT NULL DEFAULT 0,
  media_type ENUM('Movie','TV_Show','Book') NOT NULL,
  CONSTRAINT chk_average_rating CHECK (average_rating BETWEEN 0 AND 10)
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS movie (
  media_id BIGINT UNSIGNED PRIMARY KEY,
  duration_minutes INT UNSIGNED NOT NULL,
  director VARCHAR(255) NOT NULL,
  CONSTRAINT chk_movie_duration CHECK (duration_minutes > 0),
  CONSTRAINT fk_movie_media FOREIGN KEY (media_id)
    REFERENCES media(media_id) ON DELETE CASCADE ON UPDATE CASCADE
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS tv_show (
  media_id BIGINT UNSIGNED PRIMARY KEY,
  season_count INT UNSIGNED NOT NULL,
  episode_count INT UNSIGNED NOT NULL,
  CONSTRAINT chk_season_count CHECK (season_count > 0),
  CONSTRAINT chk_episode_count CHECK (episode_count > 0),
  CONSTRAINT fk_tv_media FOREIGN KEY (media_id)
    REFERENCES media(media_id) ON DELETE CASCADE ON UPDATE CASCADE
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS book (
  media_id BIGINT UNSIGNED PRIMARY KEY,
  page_count INT UNSIGNED NOT NULL,
  author VARCHAR(255) NOT NULL,
  publisher VARCHAR(255),
  CONSTRAINT chk_page_count CHECK (page_count > 0),
  CONSTRAINT fk_book_media FOREIGN KEY (media_id)
    REFERENCES media(media_id) ON DELETE CASCADE ON UPDATE CASCADE
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS review (
  review_id BIGINT UNSIGNED AUTO_INCREMENT PRIMARY KEY,
  user_id BIGINT UNSIGNED NOT NULL,
  media_id BIGINT UNSIGNED NOT NULL,
  rating TINYINT UNSIGNED NULL,
  review_text TEXT,
  status ENUM('Finished','In_Progress','Plan_to_Watch','Plan_to_Read') NOT NULL,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  UNIQUE KEY uq_review_user_media (user_id, media_id),
  CONSTRAINT chk_rating CHECK (rating IS NULL OR rating BETWEEN 1 AND 10),
  CONSTRAINT fk_review_user FOREIGN KEY (user_id)
    REFERENCES app_user(user_id) ON DELETE CASCADE ON UPDATE CASCADE,
  CONSTRAINT fk_review_media FOREIGN KEY (media_id)
    REFERENCES media(media_id) ON DELETE CASCADE ON UPDATE CASCADE
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS custom_list (
  list_id BIGINT UNSIGNED AUTO_INCREMENT PRIMARY KEY,
  user_id BIGINT UNSIGNED NOT NULL,
  list_name VARCHAR(150) NOT NULL,
  description TEXT,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  CONSTRAINT fk_list_user FOREIGN KEY (user_id)
    REFERENCES app_user(user_id) ON DELETE CASCADE ON UPDATE CASCADE
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS list_item (
  list_id BIGINT UNSIGNED NOT NULL,
  media_id BIGINT UNSIGNED NOT NULL,
  added_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (list_id, media_id),
  CONSTRAINT fk_item_list FOREIGN KEY (list_id)
    REFERENCES custom_list(list_id) ON DELETE CASCADE ON UPDATE CASCADE,
  CONSTRAINT fk_item_media FOREIGN KEY (media_id)
    REFERENCES media(media_id) ON DELETE CASCADE ON UPDATE CASCADE
) ENGINE=InnoDB;
```

### A.2 SQL views

```sql
-- View 1: Enriched catalog view (database/04_idil_view_and_analytics.sql)
CREATE OR REPLACE VIEW v_media_catalog_enriched AS
SELECT
    m.media_id, m.title, m.media_type, m.release_year, m.genre,
    m.average_rating, m.total_vote_count,
    mv.director, mv.duration_minutes,
    tv.season_count, tv.episode_count,
    b.author, b.publisher, b.page_count,
    COALESCE(lc.list_appearances, 0) AS list_appearances
FROM media m
LEFT JOIN movie mv ON mv.media_id = m.media_id
LEFT JOIN tv_show tv ON tv.media_id = m.media_id
LEFT JOIN book b ON b.media_id = m.media_id
LEFT JOIN (
    SELECT media_id, COUNT(*) AS list_appearances
    FROM list_item
    GROUP BY media_id
) lc ON lc.media_id = m.media_id;

-- View 2: User library activity summary (database/ece/07_library_activity_view.sql)
CREATE OR REPLACE VIEW v_library_activity AS
SELECT u.user_id, u.username, m.media_type,
       COUNT(*) AS entries,
       SUM(r.status = 'Finished') AS finished_entries,
       SUM(r.status = 'In_Progress') AS in_progress_entries,
       SUM(r.status IN ('Plan_to_Read', 'Plan_to_Watch')) AS planned_entries,
       COUNT(r.rating) AS rating_count,
       ROUND(AVG(r.rating), 2) AS average_rating,
       MAX(r.created_at) AS last_logged_at
FROM review r
JOIN app_user u ON u.user_id = r.user_id
JOIN media m ON m.media_id = r.media_id
GROUP BY u.user_id, u.username, m.media_type;
```

### A.3 Secondary indexes

```sql
-- Catalog and custom list indexes (database/05_idil_catalog_list_indexes.sql)
CREATE INDEX idx_media_type_genre_year_rating
    ON media (media_type, genre, release_year, average_rating);
CREATE INDEX idx_list_item_media_list
    ON list_item (media_id, list_id);
CREATE INDEX idx_custom_list_user_created
    ON custom_list (user_id, created_at);

-- Review analytical indexes (database/ece/11_review_indexes.sql)
CREATE INDEX idx_review_status_date_media_user_rating
    ON review (status, created_at, media_id, user_id, rating);
CREATE INDEX idx_review_user_status_media
    ON review (user_id, status, media_id);
```

### A.4 Five non-trivial analytical SQL queries

```sql
-- Query 1: Genre and media-type leaderboard (5-table JOIN + GROUP BY/HAVING + DENSE_RANK)
SELECT
    m.media_type, m.genre,
    COUNT(DISTINCT m.media_id) AS title_count,
    ROUND(AVG(m.average_rating), 2) AS avg_genre_rating,
    COUNT(li.list_id) AS total_list_inclusions,
    ROUND(AVG(mv.duration_minutes), 1) AS avg_movie_minutes,
    ROUND(AVG(tv.season_count), 1) AS avg_tv_seasons,
    ROUND(AVG(b.page_count), 1) AS avg_book_pages,
    DENSE_RANK() OVER (
        PARTITION BY m.media_type
        ORDER BY AVG(m.average_rating) DESC, COUNT(li.list_id) DESC
    ) AS genre_rank_in_type
FROM media m
LEFT JOIN movie mv ON mv.media_id = m.media_id
LEFT JOIN tv_show tv ON tv.media_id = m.media_id
LEFT JOIN book b ON b.media_id = m.media_id
LEFT JOIN list_item li ON li.media_id = m.media_id
WHERE m.genre IS NOT NULL
GROUP BY m.media_type, m.genre
HAVING COUNT(DISTINCT m.media_id) >= 5
ORDER BY m.media_type ASC, genre_rank_in_type ASC;

-- Query 2: Most-curated above-average titles (4-table JOIN + correlated subquery + GROUP BY/HAVING)
SELECT
    m.media_id, m.title, m.media_type, m.genre, m.release_year, m.average_rating,
    COUNT(DISTINCT cl.list_id) AS list_count,
    COUNT(DISTINCT u.user_id) AS distinct_curators
FROM media m
JOIN list_item li ON li.media_id = m.media_id
JOIN custom_list cl ON cl.list_id = li.list_id
JOIN app_user u ON u.user_id = cl.user_id
WHERE m.average_rating > (
    SELECT AVG(m2.average_rating)
    FROM media m2
    WHERE m2.media_type = m.media_type
      AND m2.average_rating > 0
)
GROUP BY m.media_id, m.title, m.media_type, m.genre, m.release_year, m.average_rating
HAVING COUNT(DISTINCT u.user_id) >= 3
ORDER BY distinct_curators DESC, list_count DESC, m.average_rating DESC
LIMIT 20;

-- Query 3: Recent active reviewers (3-table JOIN + CTE + HAVING + DENSE_RANK)
WITH activity AS (
    SELECT u.user_id, u.username, COUNT(*) AS rated_completions,
           COUNT(DISTINCT m.media_type) AS formats,
           ROUND(AVG(r.rating), 2) AS average_rating
    FROM review r
    JOIN app_user u ON u.user_id = r.user_id
    JOIN media m ON m.media_id = r.media_id
    WHERE r.status = 'Finished' AND r.rating IS NOT NULL
      AND r.created_at >= '2026-11-15' AND r.created_at < '2026-11-22'
    GROUP BY u.user_id, u.username
    HAVING COUNT(*) >= 2
)
SELECT DENSE_RANK() OVER (ORDER BY rated_completions DESC, formats DESC) AS activity_rank,
       username, rated_completions, formats, average_rating
FROM activity
ORDER BY activity_rank, username
LIMIT 8;

-- Query 4: Book completion by registration cohort (3-table JOIN + correlated EXISTS + GROUP BY/HAVING)
SELECT YEAR(u.registration_date) AS registration_year,
       QUARTER(u.registration_date) AS registration_quarter,
       COUNT(DISTINCT u.user_id) AS cross_format_readers,
       COUNT(*) AS book_entries,
       SUM(r.status = 'Finished') AS books_finished,
       ROUND(100 * SUM(r.status = 'Finished') / COUNT(*), 2) AS completion_pct
FROM review r
JOIN app_user u ON u.user_id = r.user_id
JOIN media m ON m.media_id = r.media_id
WHERE m.media_type = 'Book'
  AND EXISTS (
      SELECT 1 FROM review screen
      JOIN media title ON title.media_id = screen.media_id
      WHERE screen.user_id = r.user_id AND screen.status = 'Finished'
        AND title.media_type IN ('Movie', 'TV_Show')
  )
GROUP BY YEAR(u.registration_date), QUARTER(u.registration_date)
HAVING COUNT(DISTINCT u.user_id) >= 30
ORDER BY registration_year, registration_quarter;

-- Query 5: Weekly rating trends (CTE + LAG + vote-weighted 4-week rolling window)
WITH weekly AS (
    SELECT m.media_type,
           DATE_SUB(DATE(r.created_at), INTERVAL WEEKDAY(r.created_at) DAY) AS week_start,
           COUNT(r.rating) AS votes, SUM(r.rating) AS points
    FROM review r
    JOIN media m ON m.media_id = r.media_id
    WHERE r.status = 'Finished' AND r.rating IS NOT NULL
      AND r.created_at >= '2026-10-26' AND r.created_at < '2026-11-30'
    GROUP BY m.media_type, week_start
)
SELECT media_type, week_start, votes,
       ROUND(points / votes, 2) AS weekly_rating,
       ROUND(points / votes - LAG(points / votes) OVER (
           PARTITION BY media_type ORDER BY week_start
       ), 2) AS change_from_previous_week,
       ROUND(SUM(points) OVER trailing_weeks / SUM(votes) OVER trailing_weeks, 2) AS trailing_rating
FROM weekly
WINDOW trailing_weeks AS (
    PARTITION BY media_type ORDER BY week_start ROWS BETWEEN 3 PRECEDING AND CURRENT ROW
)
ORDER BY media_type, week_start;
```

### A.5 Transaction (`COMMIT` / `ROLLBACK`) and aggregate update pattern (`database/ece/13_review_transaction_proof.sql`)

```sql
-- Atomic review insert + aggregate recalculation (COMMIT)
START TRANSACTION;
SELECT media_id, total_vote_count, average_rating
INTO locked_media, before_count, before_average
FROM media WHERE media_id = probe_media FOR UPDATE;

INSERT INTO review (user_id, media_id, status, rating)
VALUES (probe_user, probe_media, 'Finished', 8);

SELECT COUNT(rating), COALESCE(AVG(CAST(rating AS DECIMAL(14,12))), 0)
INTO actual_count, actual_average
FROM review WHERE media_id = probe_media;

UPDATE media
SET total_vote_count = actual_count, average_rating = actual_average
WHERE media_id = probe_media;
COMMIT;

-- Staged rating clear reverted via ROLLBACK
START TRANSACTION;
SELECT media_id INTO locked_media FROM media WHERE media_id = probe_media FOR UPDATE;
UPDATE review SET rating = NULL WHERE user_id = probe_user AND media_id = probe_media;
SELECT COUNT(rating), COALESCE(AVG(CAST(rating AS DECIMAL(14,12))), 0)
INTO actual_count, actual_average
FROM review WHERE media_id = probe_media;
UPDATE media
SET total_vote_count = actual_count, average_rating = actual_average
WHERE media_id = probe_media;
ROLLBACK;
```

### A.6 Database roles and `GRANT` / `REVOKE` (`database/03_app_account.sql` & `database/privileges/`)

```sql
-- Least-privilege runtime account (database/03_app_account.sql)
CREATE USER 'mediary_user'@'localhost' IDENTIFIED BY RANDOM PASSWORD;
GRANT SELECT, INSERT, UPDATE, DELETE ON mediary_db.* TO 'mediary_user'@'localhost';

-- Role-based privilege proof (database/privileges/01_profiles.sql, 02 & 03)
CREATE ROLE 'mediary_evidence_reader', 'mediary_evidence_editor';
GRANT SELECT ON mediary_test_db.privilege_probe TO 'mediary_evidence_reader';
GRANT SELECT, INSERT, UPDATE ON mediary_test_db.privilege_probe TO 'mediary_evidence_editor';
GRANT 'mediary_evidence_reader' TO 'priv_reader'@'localhost';
GRANT 'mediary_evidence_editor' TO 'priv_editor'@'localhost';
SET DEFAULT ROLE 'mediary_evidence_reader' TO 'priv_reader'@'localhost';
SET DEFAULT ROLE 'mediary_evidence_editor' TO 'priv_editor'@'localhost';

-- Grant and subsequently revoke UPDATE on the reader role
GRANT UPDATE ON mediary_test_db.privilege_probe TO 'mediary_evidence_reader';
REVOKE UPDATE ON mediary_test_db.privilege_probe FROM 'mediary_evidence_reader';
```
