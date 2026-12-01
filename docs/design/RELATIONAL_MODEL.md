# Mediary logical relational model

The [relational diagram](mediary_relational.mmd) represents the eight application base tables defined in [`database/01_schema.sql`](../../database/01_schema.sql). Every table uses InnoDB. This verification covers the checked-in schema and scripts. The [conceptual explanation](EER_EXPLANATION.md) identifies rules whose enforcement extends beyond the foreign keys.

## Relations and attributes

**Notation.** All attributes are `NOT NULL` unless marked `NULL`. `AI` means `AUTO_INCREMENT`. `PK`, `FK`, and `UQ` identify the primary key, foreign keys, and separately declared uniqueness constraints. Nullable columns have an implicit default of `NULL`. All four timestamp columns use `DATETIME DEFAULT CURRENT_TIMESTAMP` as specified in the table below. No timestamp column in the base schema has an automatic `ON UPDATE CURRENT_TIMESTAMP` clause.

| Relation | Attributes in DDL order |
|---|---|
| `app_user` | `user_id BIGINT UNSIGNED PK AI` · `username VARCHAR(50) UQ` · `email VARCHAR(255) UQ` · `password_hash VARCHAR(255)` · `role ENUM('Admin','Standard') DEFAULT 'Standard'` · `registration_date DATETIME DEFAULT CURRENT_TIMESTAMP` |
| `media` | `media_id BIGINT UNSIGNED PK AI` · `title VARCHAR(255)` · `release_year SMALLINT UNSIGNED NULL` · `genre VARCHAR(80) NULL` · `summary TEXT NULL` · `average_rating DECIMAL(4,2) DEFAULT 0.00` · `total_vote_count INT UNSIGNED DEFAULT 0` · `media_type ENUM('Movie','TV_Show','Book')` |
| `movie` | `media_id BIGINT UNSIGNED PK FK` · `duration_minutes INT UNSIGNED` · `director VARCHAR(255)` |
| `tv_show` | `media_id BIGINT UNSIGNED PK FK` · `season_count INT UNSIGNED` · `episode_count INT UNSIGNED` |
| `book` | `media_id BIGINT UNSIGNED PK FK` · `page_count INT UNSIGNED` · `author VARCHAR(255)` · `publisher VARCHAR(255) NULL` |
| `review` | `review_id BIGINT UNSIGNED PK AI` · `user_id BIGINT UNSIGNED FK` · `media_id BIGINT UNSIGNED FK` · `rating TINYINT UNSIGNED NULL` · `review_text TEXT NULL` · `status ENUM('Finished','In_Progress','Plan_to_Watch','Plan_to_Read')` · `created_at DATETIME DEFAULT CURRENT_TIMESTAMP` |
| `custom_list` | `list_id BIGINT UNSIGNED PK AI` · `user_id BIGINT UNSIGNED FK` · `list_name VARCHAR(150)` · `description TEXT NULL` · `created_at DATETIME DEFAULT CURRENT_TIMESTAMP` |
| `list_item` | `list_id BIGINT UNSIGNED FK` · `media_id BIGINT UNSIGNED FK` · `added_at DATETIME DEFAULT CURRENT_TIMESTAMP`. The PK is the ordered pair `(list_id, media_id)`. |

## Keys and check constraints

Candidate keys below follow from the declared uniqueness and non-nullability rules. The primary key supplies uniqueness wherever the “Additional UNIQUE” column is empty.

| Relation | Primary key | Candidate keys | Additional UNIQUE | Named CHECK constraints | Nullable attributes |
|---|---|---|---|---|---|
| `app_user` | `(user_id)` | `(user_id)`, `(username)`, `(email)` | `username` and `email`, each independently | None | None |
| `media` | `(media_id)` | `(media_id)` | None | `chk_average_rating`: `average_rating BETWEEN 0 AND 10` | `release_year`, `genre`, `summary` |
| `movie` | `(media_id)` | `(media_id)` | None | `chk_movie_duration`: `duration_minutes > 0` | None |
| `tv_show` | `(media_id)` | `(media_id)` | None | `chk_season_count`: `season_count > 0` and `chk_episode_count`: `episode_count > 0` | None |
| `book` | `(media_id)` | `(media_id)` | None | `chk_page_count`: `page_count > 0` | `publisher` |
| `review` | `(review_id)` | `(review_id)`, `(user_id, media_id)` | `uq_review_user_media (user_id, media_id)` | `chk_rating`: `rating IS NULL OR rating BETWEEN 1 AND 10` | `rating`, `review_text` |
| `custom_list` | `(list_id)` | `(list_id)` | None | None | `description` |
| `list_item` | `(list_id, media_id)` | `(list_id, media_id)` | None | None | None |

Media titles may repeat. Custom list names may repeat, including within one user's lists. The enum and unsigned integer domains are SQL type constraints. For example, unsigned `release_year` has no SQL check for the application's narrower year range. Media-dependent planned review statuses are validated in Java. [Base DDL](../../database/01_schema.sql) · [Admin validation](../../src/main/java/com/mediary/admin/AdminMediaService.java#L157) · [Review validation](../../src/main/java/com/mediary/review/ReviewService.java#L128)

## Foreign keys and referential actions

All eight foreign keys are mandatory on the child side. `ON DELETE CASCADE` removes dependent rows when the referenced parent is deleted. `ON UPDATE CASCADE` changes the dependent key values when the referenced parent key changes.

| Constraint | Child column | Referenced parent column | ON DELETE | ON UPDATE |
|---|---|---|---|---|
| `fk_movie_media` | `movie.media_id` | `media.media_id` | CASCADE | CASCADE |
| `fk_tv_media` | `tv_show.media_id` | `media.media_id` | CASCADE | CASCADE |
| `fk_book_media` | `book.media_id` | `media.media_id` | CASCADE | CASCADE |
| `fk_review_user` | `review.user_id` | `app_user.user_id` | CASCADE | CASCADE |
| `fk_review_media` | `review.media_id` | `media.media_id` | CASCADE | CASCADE |
| `fk_list_user` | `custom_list.user_id` | `app_user.user_id` | CASCADE | CASCADE |
| `fk_item_list` | `list_item.list_id` | `custom_list.list_id` | CASCADE | CASCADE |
| `fk_item_media` | `list_item.media_id` | `media.media_id` | CASCADE | CASCADE |

A user deletion removes the user's reviews and custom lists, with list deletion cascading further to memberships. A title deletion removes its subtype rows, reviews, and memberships. The list header survives title deletion. The vote count and average on surviving titles are outside the FK actions and need separate maintenance when an account is deleted. [Base DDL](../../database/01_schema.sql#L50)

## Views, indexes, and supporting scripts

| Script | Objects and scope |
|---|---|
| [`04_idil_view_and_analytics.sql`](../../database/04_idil_view_and_analytics.sql) | Defines `v_media_catalog_enriched` against `mediary_db`. |
| [`05_idil_catalog_list_indexes.sql`](../../database/05_idil_catalog_list_indexes.sql) | Defines `idx_media_type_genre_year_rating` on `media(media_type, genre, release_year, average_rating)`, `idx_list_item_media_list` on `list_item(media_id, list_id)`, and `idx_custom_list_user_created` on `custom_list(user_id, created_at)`. The script names `mediary_db`, and the isolated benchmarks reproduce these indexes separately. |
| [`07_library_activity_view.sql`](../../database/ece/07_library_activity_view.sql) | Defines `v_library_activity` in `mediary_test_db` for review evidence. |
| [`11_review_indexes.sql`](../../database/ece/11_review_indexes.sql) | Defines `idx_review_status_date_media_user_rating` on `review(status, created_at, media_id, user_id, rating)` and `idx_review_user_status_media` on `review(user_id, status, media_id)` in `mediary_test_db`. |

The secondary indexes are non-unique. They affect access paths while leaving the candidate keys and conceptual cardinalities unchanged. The views are query-derived relations. The seed, setup, and privilege scripts provision environment or fixture state. Temporary loader tables and the isolated privilege probe are evidence objects and are excluded from the application schema. [Sample seed](../../database/02_sample_data.sql) · [Loader](../../database/ece/06_review_bulk_load.sql) · [Privilege probe](../../database/privileges/01_profiles.sql)
