# Mediary
## BIL372 Database Systems — Final Project Report Draft

**Authors:** Ece Karakaş and İdil Tolunay
**Submission deadline:** December 3, 2026, 23:59 Istanbul time

## 1. Real-World Problem Definition

People who watch films and television or read books often maintain separate records of what they have finished, what they plan to start, and how they evaluated each title. A catalog describes a title once, whereas completion status, ratings, reviews, and collection membership depend on an individual user. Storing these different kinds of information together in a flat record would duplicate catalog details and make updates difficult to keep consistent.

Mediary provides a shared catalog for films, television shows, and books. Users can browse the catalog, maintain a personal library, publish eligible written reviews, and place titles in custom lists. Administrators maintain the shared catalog. The database separates title metadata from user interactions and list membership. This structure supports both transactional work, such as updating a rating, and analytical work, such as comparing activity across media types.

## 2. Requirements Analysis

### 2.1 Actors and application scope

**Table 1.** Application actors and supported operations.

| Actor | Supported operations |
|---|---|
| Guest | Browse and filter the catalog, examine title details and community reviews from the catalog, register, and sign in. |
| Standard user | Record a media interaction with a consumption status and optional rating or review. View and filter personal library entries, edit or delete owned entries, and manage owned custom lists and their memberships. |
| Application Admin | Perform Standard-user operations and create, update, or delete catalog entries and their type-specific details. |

The project covers catalog maintenance, user interaction tracking, collection curation, and SQL analysis. Streaming, external catalog synchronization, and messaging are outside the project scope. [Project overview](../README.md) · [Scope and ownership](MASTER_ROADMAP.md#L7) · [API contract](API_CONTRACT.md)

### 2.2 Business and integrity rules

1. An account has a unique username and email address. Self-registration creates a Standard account. Application authorization uses server-side session identity, and password hashes are stored using BCrypt.
2. A catalog item is a film, television show, or book. Its type determines the required subtype details. Catalog creation writes the base row and its matching subtype together.
3. A user can record at most one interaction per title. Its status is required, and its integer rating is optional and lies between 1 and 10 when present. Planned reading applies to books, and planned viewing applies to films and television. The owner controls editing and deletion.
4. A public review is a nonblank written comment associated with a finished or in-progress interaction. A rating without eligible text still contributes to the title aggregate. The personal library includes the current user's interactions, with optional filtering by status.
5. Every custom list has one owner. A title can appear once in a given list and may appear in multiple lists. List and membership operations are restricted to the list owner.
6. Review changes and their effect on the stored rating mean and vote count must commit together. Database privileges for the runtime connection and evidence roles are managed independently from application account roles.

[Schema](../database/01_schema.sql) · [Authentication](../src/main/java/com/mediary/user/AuthController.java) · [Review rules](../src/main/java/com/mediary/review/ReviewService.java) · [Community review query](../src/main/java/com/mediary/review/ReviewRepository.java#L93) · [List ownership](../src/main/java/com/mediary/customlist/CustomListService.java#L109)

## 3. Conceptual Design (EER)

The EER model distinguishes catalog entities, application users, interactions, and memberships. `APP_USER` owns zero or more `CUSTOM_LIST` entities and records zero or more `REVIEW` interactions. Each list has precisely one owner. Every review has one author and concerns one `MEDIA` entity. A media entity can receive zero or more reviews. The review entity resolves the user–media many-to-many relationship and stores status, rating, text, and creation time. My Library projects the user's reviews and associated titles.

`LIST_ITEM` resolves the list–media many-to-many relationship and records when the title was added. A list may be empty and a title may belong to no lists. Every membership requires one list and one title. The pair of parent identifiers forms the entire membership key, making `LIST_ITEM` an identification-dependent associative entity. Reviews and lists are existence-dependent through foreign keys and have their own primary identifiers.

### 3.1 Conceptual specialization and enforcement

`MEDIA` is a supertype. `MOVIE`, `TV_SHOW`, and `BOOK` inherit its identity and carry type-specific attributes. The intended specialization is **total, disjoint, and discriminator-consistent**. Every catalog item must belong to one subtype, can belong to at most one, and must belong to the subtype named by `media_type`.

The required `media_type` enum establishes the discriminator domain. Each subtype's shared primary and foreign key establishes mandatory subtype-to-parent participation and permits at most one child in that subtype table. Across all three subtype tables, MySQL still permits a base row with no subtype, overlapping subtype rows, or a subtype inconsistent with the discriminator. The Java admin service inserts the matching subtype in the same transaction as the base row and rejects changes to an existing title's type. On update it can insert a missing matching subtype. The separate SQL integrity audits detect incomplete, overlapping, and mismatched specialization. İdil's catalog fixture returned zero violations in all three audits.

![Conceptual EER model. Every media instance belongs to exactly one matching subtype in the conceptual model. The diagram note distinguishes this total and disjoint rule from the per-table SQL foreign-key and uniqueness constraints.](design/figures/mediary_eer.svg)

**Figure 1.** Conceptual EER model. Every media instance belongs to exactly one matching subtype in the conceptual model. The diagram note distinguishes this total and disjoint rule from the per-table SQL foreign-key and uniqueness constraints. [PNG version](design/figures/mediary_eer.png)

[EER source](design/mediary_eer.mmd) · [Entity and participation specification](design/EER_EXPLANATION.md) · [Admin write path](../src/main/java/com/mediary/admin/AdminMediaService.java) · [Specialization audits](../database/04_idil_view_and_analytics.sql#L112) · [Recorded audit results](IDIL_DB_EVIDENCE.md#2-disjoint--total-specialization-audit--sql-constraint-tests)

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

All eight foreign keys declare `ON DELETE CASCADE` and `ON UPDATE CASCADE` [8]. Deleting a list removes its memberships. Deleting a title removes its subtype, reviews, and memberships while preserving list headers. Deleting an account removes its reviews and lists, with list memberships removed transitively. The effect on surviving titles' aggregate values requires separate maintenance.

![Relational schema. The eight relations show their stored attributes and keys. Each individual subtype relationship permits zero or one child in SQL, as distinct from the across-subtype rule in Figure 1.](design/figures/mediary_relational.svg)

**Figure 2.** Relational schema. The eight relations show their stored attributes and keys. Each individual subtype relationship permits zero or one child in SQL, as distinct from the across-subtype rule in Figure 1. [PNG version](design/figures/mediary_relational.png)

[Relational diagram source](design/mediary_relational.mmd) · [Exact column types, keys, and FK actions](design/RELATIONAL_MODEL.md) · [Authoritative DDL](../database/01_schema.sql)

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

The stored `media.average_rating` and `media.total_vote_count` are **intentional cross-relation denormalization**. Their values replicate a summary obtainable from reviews, enabling display, filtering, and sorting without aggregating reviews for every catalog read. Within `media`, both still depend on `media_id`, so this redundancy does not violate the within-relation BCNF analysis. It creates a synchronization obligation for every change to the underlying ratings. [Full normalization analysis](design/NORMALIZATION.md) · [Catalog query](../src/main/java/com/mediary/media/MediaRepository.java)

## 5. Database Implementation

### 5.1 Technology and environment

The application targets Java 17 and uses Spring Boot 3.5.16, Spring MVC, Spring JDBC, Spring Security, Thymeleaf, Bootstrap, and MySQL Connector/J. Maven manages dependencies and automated tests. The application schema is `mediary_db` on MySQL 8 with InnoDB storage. The local runtime account is `mediary_user`, with its password supplied through `MEDIARY_DB_PASSWORD`. The setup guide specifies database creation, schema loading, sample data, account provisioning, and the registration and promotion workflow for a demo administrator.

**Table 4.** Software environments for the recorded database experiments.

| Recorded evidence | Environment |
|---|---|
| Ece's review dataset, query plans, and transaction results | MySQL Community Server 8.0.46 on Linux in isolated `mediary_test_db`. |
| İdil's catalog and curation measurements | Windows 11, Java 21.0.10 targeting Java 17 bytecode, Maven 3.9.16, and MySQL Community Server 8.0.45. |
| MySQL privilege demonstration | MySQL 8.0.46 on a disposable instance with a private Unix socket and TCP disabled. |

[Build configuration](../pom.xml) · [Fresh-clone setup](SETUP.md) · [Ece environment](ECE_DB_EVIDENCE.md) · [İdil environment](IDIL_DB_EVIDENCE.md) · [Privilege environment](MYSQL_PRIVILEGE_EVIDENCE.md)

### 5.2 JDBC architecture

The browser renders Thymeleaf pages and calls JSON endpoints using same-origin requests. Spring MVC controllers translate HTTP inputs and responses. Services validate business rules, check ownership against the session identity, and define transaction boundaries. Repositories execute SQL using Spring JDBC `JdbcTemplate` [9] and Connector/J through the configured datasource. Query values are bound as parameters, and the catalog resolves sort options through a fixed allowlist. Spring Security provides sessions, CSRF protection [10], and route authorization. This separates presentation, business logic, and data access while retaining explicit SQL for the relational operations.

![Application architecture. Requests pass through Spring Security and MVC to services and repositories. The service layer defines transaction boundaries for review and catalog writes, and the datasource connects to MySQL through Connector/J.](design/figures/mediary_architecture.svg)

**Figure 3.** Application architecture. Requests pass through Spring Security and MVC to services and repositories. The service layer defines transaction boundaries for review and catalog writes, and the datasource connects to MySQL through Connector/J. [PNG version](design/figures/mediary_architecture.png)

[Architecture diagram source](design/mediary_architecture.mmd) · [Catalog SQL and sorting](../src/main/java/com/mediary/media/MediaRepository.java) · [Review transactions](../src/main/java/com/mediary/review/ReviewService.java) · [Security configuration](../src/main/java/com/mediary/config/SecurityConfig.java)

### 5.3 Tables and constraints

The DDL uses unsigned integer identifiers, required foreign keys, explicit enums, and `DATETIME` creation defaults. `review.rating` is nullable and has a 1–10 check when present. The stored media mean is `DECIMAL(4,2)`, constrained to 0–10. Subtype checks require positive duration, season count, episode count, and page count. Username and email are independently unique. The review pair and list-membership pair prevent duplicates. Titles and list names may repeat.

MySQL enforces the declared keys, column domains, and referential actions. Java handles authenticated ownership, status compatibility by media type, and transactional subtype creation. The catalog evidence records MySQL rejecting an average of 11, a duplicate membership key, and an invalid membership FK. A combined negative subtype case used an invalid duration and invalid parent, so it does not isolate which constraint fired. The review evidence independently demonstrates a duplicate review pair and a missing media parent. [Base DDL](../database/01_schema.sql) · [Catalog constraint evidence](IDIL_DB_EVIDENCE.md) · [Review constraint proof](../database/ece/13_review_transaction_proof.sql)

### 5.4 SQL views

**Table 5.** SQL views and their verified outputs.

| View | Definition and purpose | Evidence |
|---|---|---|
| `v_media_catalog_enriched` | Joins `media` to all three subtype tables and to a grouped list-membership count. It exposes common metadata and type-specific attributes alongside the number of list appearances, with zero for titles that appear in no lists. | The catalog benchmark verifies that the view returns catalog rows ordered by list appearances. [Definition](../database/04_idil_view_and_analytics.sql#L19) · [View test](../src/test/java/com/mediary/media/MediaListBatchLoaderTest.java#L77) |
| `v_library_activity` | Groups review interactions by user and media type. It returns total entries, finished/in-progress/planned counts, number of ratings, mean rating, and most recent activity. It supports a library activity summary without exposing emails or password hashes. | The isolated run returned **7,500** groups totaling **250,000** entries and **159,723** non-null ratings. [Definition](../database/ece/07_library_activity_view.sql) · [Result](ECE_DB_EXPLAIN_ANALYZE.txt#L16) |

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

İdil's distinct JDBC benchmark fixture uses `PreparedStatement.addBatch()` and `executeBatch()` with batches of 500. It inserted 3,000 media rows, 3,000 corresponding subtype rows, 150 accounts, 1,500 custom lists, and 15,000 memberships. The sum of the verified per-table counts is **22,650 inserted rows**. The source evidence reports **3,819 ms** for the load, but its stated total of 19,650 is lower by exactly the 3,000 subtype rows. The total here is calculated from the loader's separately asserted counts. The original elapsed time is retained, and the throughput figure derived from the inconsistent total is excluded. Its catalog scores and list activity are synthetic inputs for curation analysis. The review-integrity audit used Ece's separate fixture, whose stored aggregates were calculated from its review rows.

[Review loader](../database/ece/06_review_bulk_load.sql) · [Independent review audit](../database/ece/12_review_dataset_audit.sql) · [Raw counts and timings](ECE_DB_EXPLAIN_ANALYZE.txt#L4) · [JDBC batch evidence](IDIL_DB_EVIDENCE.md#1-jdbc-batch-data-loader-proof-medialistbatchloaderjava) · [Per-table count assertions](../src/test/java/com/mediary/media/MediaListBatchLoaderTest.java#L25)

### 5.6 Secondary indexes

**Table 7.** Secondary indexes and their intended access paths.

| Index | Indexed columns | Purpose |
|---|---|---|
| `idx_media_type_genre_year_rating` | `media(media_type, genre, release_year, average_rating)` | Narrow catalog scans with type and genre equalities and year and rating limits. |
| `idx_list_item_media_list` | `list_item(media_id, list_id)` | Support reverse membership lookup beginning with a title. |
| `idx_custom_list_user_created` | `custom_list(user_id, created_at)` | Support reading an owner's lists in creation-time order. |
| `idx_review_status_date_media_user_rating` | `review(status, created_at, media_id, user_id, rating)` | Cover date-window queries filtered by review status. |
| `idx_review_user_status_media` | `review(user_id, status, media_id)` | Support user-scoped review access and the completion cohort query. |

The secondary indexes are non-unique and leave the logical keys and constraints unchanged. They add storage and index-maintenance work on writes. The catalog/list and review evidence scripts specify where each index is applied. [Catalog and list indexes](../database/05_idil_catalog_list_indexes.sql) · [Review indexes](../database/ece/11_review_indexes.sql)

### 5.7 Five analytical SQL queries

**Table 8.** Analytical query methods and recorded results.

| Query | Question and SQL technique | Recorded example |
|---|---|---|
| **1. Genre and media-type leaderboard** | Groups media, subtype, and membership data by type and genre. `HAVING` requires at least five distinct titles. `DENSE_RANK` ranks genres within each media type by average score and list inclusions. Because the aggregation follows a membership join, frequently listed titles can have greater weight in the average. | Documentary ranked first among film genres, with **54 titles**, a **7.93** average, and **246** list inclusions. |
| **2. Most-curated above-average titles** | Joins media, memberships, lists, and owners. A correlated subquery compares each title's stored rating with the mean of positive title averages in its type. `HAVING` requires at least three distinct curators. | The leading record, **Shattered Signal #71**, had a **9.67** rating and appeared in **27** lists owned by **27** distinct curators. |
| **3. Recent active reviewers** | Joins reviews, users, and titles for November 15–21, 2026. It counts rated completions and distinct formats per user, excludes users with fewer than two completions, and ranks by count and format breadth. | `ece_fixture_686` ranked first with **5** rated completions across **3** formats and a **4.60** mean rating. |
| **4. Book completion by registration cohort** | Groups book interactions by registration quarter. A correlated `EXISTS` requires the user to have finished a film or television title. The completion rate is the fraction of selected book entries marked finished. `HAVING` requires at least 30 distinct readers per cohort. | In 2024 Q1, **648** readers completed **12,983 / 21,572** book entries (**60.18%**). Q2, Q3, and Q4 rates were **59.33%**, **59.45%**, and **60.00%**. |
| **5. Weekly rating trends** | Groups finished, rated interactions by media type and week. `LAG` compares each week's mean with the previous observed week. The trailing window divides the sum of rating points by the sum of votes across up to four weeks, weighting weeks by their vote counts. | For the week of November 23, films received **421** votes with a mean of **5.62** and a four-week weighted mean of **5.52**. |

The catalog examples come from İdil's fixture, and the review examples come from Ece's fixture. These results demonstrate the analytical operations on controlled synthetic data. Estimating real audience preferences would require observed user data and a different sampling design. [Queries 1–2](../database/04_idil_view_and_analytics.sql#L53) · [Catalog query results](IDIL_DB_EVIDENCE.md) · [Query 3](../database/ece/08_recent_reviewers.sql) · [Query 4](../database/ece/09_book_completion_cohorts.sql) · [Query 5](../database/ece/10_weekly_rating_trends.sql) · [Review query outputs](ECE_DB_EXPLAIN_ANALYZE.txt#L409)

### 5.8 Execution plans and performance comparison

MySQL reports measured iterator times in milliseconds in `EXPLAIN ANALYZE` output [11]. Ece's runner warmed each query once and captured three executions before and after the review indexes were added. Each value in the Ece rows below is the median completion time of the plan's top iterator. The same 250,000 review rows were used in both phases, and all three query result sets compared equal. İdil's timings are recorded measurements from a separate catalog/list fixture of 3,003 titles and 15,000 memberships. The indexed catalog time of 0.055 ms rounds the raw iterator completion time of 0.0552 ms. The repository preserves the list curation comparison as summarized evidence.

**Table 9.** Recorded before-and-after execution times and observed plan changes.

| Workload | Before (ms) | After (ms) | Observed plan change |
|---|---:|---:|---|
| Catalog filtered browse | 2.41 | 0.055 | The full media scan changed to a range scan using the type/genre/year/rating index. |
| List curation join | 2.19 | 0.354 | The media scan changed to indexed media access and a covering membership lookup. |
| Recent active reviewers | 62.10 | 3.40 | The 250,000-row review scan changed to a covering status/date range scan of 1,535 entries. |
| Book completion by cohort | 495.00 | 266.00 | The semijoin materialization and user-key lookups used covering index access. One scan still visited 250,000 index entries. |
| Weekly rating trends | 58.70 | 8.26 | The 250,000-row review scan changed to a covering status/date range scan of 7,592 entries. |

The access-path changes explain the larger reductions in the selective date-window queries. The cohort query processes a broader population, which limits the gain even when covering indexes reduce base-row access. The timings are local to each fixture, MySQL version, and measurement protocol. They measure SQL execution in the recorded environment. A deployment latency benchmark would require separate end-to-end measurements. [Catalog plans](IDIL_DB_EVIDENCE.md#4-index-performance-comparison-database05_idil_catalog_list_indexessql) · [Review measurement method](ECE_DB_EVIDENCE.md#index-comparison) · [Raw review plans](ECE_DB_EXPLAIN_ANALYZE.txt#L24)

### 5.9 Transactions

The admin service creates a media row and its matching subtype within one Spring transaction. The integration test injects a subtype insert failure and checks that no orphan base row remains. Review writes use a `READ_COMMITTED` transaction and lock the media row with `SELECT … FOR UPDATE` before changing the interaction. Updating or deleting an existing review also checks its owner. The write then recalculates `COUNT(rating)` and the mean of non-null ratings before commit.

The loader and application compute averages using decimal-cast ratings and round at the stored two-decimal scale. An earlier audit identified two double-rounding discrepancies. For instance, `897 / 173` is just below `5.185` and correctly stores as `5.18`. An intermediate value of `5.1850` would have yielded `5.19`. Preserving precision until the final conversion resolved the discrepancies, and an integration test verifies this boundary.

**Table 10.** Transaction and constraint verification results.

| SQL proof step | Actual result |
|---|---|
| `COMMIT` a rating of 8 | Vote count increased from 160 to 161 and the stored mean changed from 5.42 to 5.43. |
| Stage removal of the rating, then `ROLLBACK` | The staged values were 160 votes and 5.42. Rollback restored rating 8, 161 votes, and 5.43. |
| Attempt duplicate user/media pair | MySQL rejected it with error 1062. |
| Attempt review referencing missing media | MySQL rejected it with error 1452. |
| Remove the transaction probe | The title returned to 160 votes and 5.42. The full fixture again contained 250,000 reviews with zero aggregate mismatches. |

[Admin rollback test](../src/test/java/com/mediary/admin/AdminMediaIntegrationTest.java#L238) · [Review service](../src/main/java/com/mediary/review/ReviewService.java#L28) · [Precision test](../src/test/java/com/mediary/review/ReviewDatabaseIntegrationTest.java#L160) · [SQL transaction proof and audit](ECE_DB_EXPLAIN_ANALYZE.txt#L445)

### 5.10 Database privileges and `GRANT`/`REVOKE`

Mediary authorizes Standard and Admin users within the application using `app_user.role`. MySQL roles group privileges and allow grants on the role to be revised centrally [12]. The experiment used separate reader and editor roles on a probe table in isolated `mediary_test_db`. The runner used freshly generated credentials and a private socket with TCP disabled.

**Table 11.** Observed permissions in the MySQL privilege experiment.

| Profile or event | Actual result |
|---|---|
| Reader before the additional grant | `SELECT` succeeded. `INSERT` and `UPDATE` were denied. |
| Editor | `INSERT` and `UPDATE` succeeded. `DELETE` was denied. |
| Reader after `GRANT UPDATE` | The update succeeded, and a readback confirmed the changed value. |
| Reader after `REVOKE UPDATE` | The update was denied again. The reader still had `SELECT`, and the editor retained `UPDATE`. |
| Runtime account under the mapped fresh setup | Read all three seed titles and performed fixture DML. `CREATE TABLE` was denied. |

The denied operations returned MySQL error **1142** and SQLSTATE **42000**. `SHOW GRANTS` and readback results establish the permission changes, rather than relying solely on the commands having executed. The application integration test separately promoted a registered account, signed in again, and verified an Admin session could open Admin Studio. [Privilege evidence](MYSQL_PRIVILEGE_EVIDENCE.md) · [Actual SQL and MySQL transcript](MYSQL_PRIVILEGE_TRANSCRIPT.txt) · [Isolated Admin session test](../src/test/java/com/mediary/user/AuthNavigationIntegrationTest.java)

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
| 6. Database evidence | Run the isolated review and privilege scripts. | Console output includes the load and its repeat check, indexed and unindexed plans, transaction and FK/UNIQUE outcomes, and privilege state changes. |

![Guest catalog with media-type tabs, filter and search controls, and three media cards](screenshots/catalog.png)

**Figure 4.** Media catalog as displayed to a guest. The page shows search and filter controls, cards for a television series, a book, and a film, and the aggregate rating displayed on the film card.

![Dune detail page showing a saved 9/10 rating, review text, and the corresponding community review](screenshots/dune_review.png)

**Figure 5(a).** Saved review on the *Dune* detail page. The library entry displays its In Progress status, saved 9/10 rating, and review text in read-only mode. The title summary shows an aggregate rating of 9.00/10 from one rating, and the review also appears in the community feed.

![Dune review editor showing the selected 9/10 rating, status, review text, and editing controls](screenshots/review_editor.png)

**Figure 5(b).** Review editor for the saved *Dune* entry. The form displays the current status, optional review text, and a 10-star control with 9/10 selected. The user can clear the rating, save changes, or cancel the edit.

![My Library showing the status filter set to All statuses and an expanded Dune entry](screenshots/my_library.png)

**Figure 5(c).** My Library with the status filter set to All statuses. The page lists titles with different consumption statuses and displays the selected *Dune* entry in read-only mode.

![Custom Lists page with a selected list containing two titles and controls for managing membership](screenshots/my_list.png)

**Figure 6(a).** Custom Lists. The selected list contains a film and a book. The interface provides controls for adding catalog titles and removing existing members.

![Admin Catalog Studio showing a movie creation form and the catalog management table](screenshots/admin_page.png)

**Figure 6(b).** Admin Catalog Studio. The movie creation form shows subtype-specific fields, and the catalog table provides edit and delete controls.

### 6.2 Recorded checks and reproduction

The recorded isolated Maven run passed **76 tests with zero failures and zero skips**. Documented coverage includes authentication, session and role checks, input validation, catalog and list operations, review ownership, duplicate handling, rollback, concurrent review creation, and rating precision. The repository also includes JavaScript tests for auth transitions and review editor states. Figures 4–6 document interface states captured during the project team's browser checks. [Registration screen](screenshots/create_account.png) · [Sign-in screen](screenshots/sign_in.png)

Run from the project root on a machine with the documented local dependencies. Each database runner uses a disposable test instance.

```bash
bash scripts/test-with-mysql.sh
bash scripts/run-ece-db-evidence.sh > /tmp/mediary-review-evidence.txt
bash scripts/run-mysql-privilege-evidence.sh > /tmp/mediary-privilege-evidence.txt
```

[Application setup and demo Admin](SETUP.md) · [Recorded test summary](ECE_DB_EVIDENCE.md#application-regression-tests) · [Catalog and list coverage](IDIL_DB_EVIDENCE.md) · [Auth JavaScript tests](../src/test/js/auth.test.js) · [Review JavaScript tests](../src/test/js/review-rating.test.js)

### 6.3 Team contributions

**Table 13.** Project contributions by developer.

| Developer | Contribution |
|---|---|
| **Ece Karakaş** | Authentication and session flows, Reviews and Ratings, public reviews, My Library, and transactional review aggregate maintenance. Review fixtures, the three review analytics queries, library activity view, review indexes and plans, and review transaction proof. Fresh-clone setup corrections and the isolated MySQL privilege demonstration. |
| **İdil Tolunay** | Media catalog, search and filtering, type-specific detail pages, transactional Admin media CRUD, and Custom Lists. Catalog and list batch fixtures, two curation queries, the enriched catalog view, catalog/list indexes and plans, and subtype integrity audits. |
| **Shared work** | Schema and API alignment, relational design and normalization documentation, cross-module testing, and preparation of the final report and demonstration. |

[Team split](TEAM_SPLIT.md) · [Project tracker](../PROJECT_TRACKER.md) · [Ece's database evidence](ECE_DB_EVIDENCE.md) · [İdil's database evidence](IDIL_DB_EVIDENCE.md)

## 7. Conclusion

Mediary combines a typed catalog with user interaction tracking and custom collections using eight base relations. The logical analysis establishes BCNF under the documented dependencies and identifies stored media aggregates as intentional cross-relation redundancy. The experimental work demonstrates deterministic insertion of 250,000 reviews, two views, five analytical queries, index-dependent changes in query plans, transaction boundaries, and changes to database-level permissions. The separate fixtures give a clear basis for interpreting review and curation workloads.

The design has two material enforcement boundaries. Total and disjoint specialization relies on the application write path and SQL audits beyond the individual MySQL foreign keys. Deleting an account directly can cascade reviews while leaving stale aggregates on surviving titles. A controlled deletion transaction that recalculates affected titles would address that maintenance obligation. MySQL foreign-key cascades do not fire triggers on the cascaded rows [8], so a trigger on `review` alone would leave the account-deletion case uncovered. The performance evidence is limited to synthetic fixtures and the recorded MySQL runs. A future combined benchmark would need consistent rating data across both fixture sets.

The design and SQL evidence can be reproduced without changing the development database.

## 8. References

1. Mediary project team. (2026). [BIL372 master roadmap and report requirements](MASTER_ROADMAP.md), [team responsibilities](TEAM_SPLIT.md), and [project tracker](../PROJECT_TRACKER.md).
2. Mediary project team. (2026). [API contract v2.0](API_CONTRACT.md), [project README](../README.md), and [development setup](SETUP.md).
3. Mediary project team. (2026). [MySQL base schema](../database/01_schema.sql), [EER explanation](design/EER_EXPLANATION.md), [logical relational model](design/RELATIONAL_MODEL.md), and [normalization analysis](design/NORMALIZATION.md).
4. Ece Karakaş. (2026). [Review database evidence](ECE_DB_EVIDENCE.md) and [raw execution plan and transaction output](ECE_DB_EXPLAIN_ANALYZE.txt).
5. İdil Tolunay. (2026). [Catalog, list, and benchmark evidence](IDIL_DB_EVIDENCE.md), [catalog analytics SQL](../database/04_idil_view_and_analytics.sql), and [catalog and list index SQL](../database/05_idil_catalog_list_indexes.sql).
6. Mediary project team. (2026). [MySQL privilege demonstration](MYSQL_PRIVILEGE_EVIDENCE.md) and [recorded MySQL transcript](MYSQL_PRIVILEGE_TRANSCRIPT.txt).
7. Mediary project team. (2026). [Maven dependencies and platform configuration](../pom.xml) and [application source](../src/main).
8. Oracle. (n.d.). [FOREIGN KEY constraints](https://dev.mysql.com/doc/refman/8.0/en/create-table-foreign-keys.html). *MySQL 8.0 Reference Manual*. Accessed December 1, 2026.
9. Spring Team. (n.d.). [JdbcTemplate](https://docs.spring.io/spring-framework/docs/6.2.x/javadoc-api/org/springframework/jdbc/core/JdbcTemplate.html). *Spring Framework 6.2 API Reference*. Accessed December 1, 2026.
10. Spring Team. (n.d.). [Cross Site Request Forgery (CSRF)](https://docs.spring.io/spring-security/reference/6.5/servlet/exploits/csrf.html). *Spring Security 6.5 Reference*. Accessed December 1, 2026.
11. Oracle. (n.d.). [EXPLAIN statement](https://dev.mysql.com/doc/refman/8.0/en/explain.html). *MySQL 8.0 Reference Manual*. Accessed December 1, 2026.
12. Oracle. (n.d.). [Using roles](https://dev.mysql.com/doc/refman/8.0/en/roles.html). *MySQL 8.0 Reference Manual*. Accessed December 1, 2026.
