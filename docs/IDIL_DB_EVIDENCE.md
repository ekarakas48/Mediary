# Mediary (BIL372) — İdil Tolunay Database, Performance & Test Evidence

**Developer:** İdil Tolunay  
**Modules Owned:** Media Catalog & Search (`media/`), Media Details (`media/`), Admin Catalog CRUD & Media Transaction (`admin/`), Custom Lists & List Items (`customlist/`)  
**Environment:** Windows 11 · Java 21.0.10 (compiled for Java 17) · Spring Boot 3.5.16 (Spring JDBC) · Apache Maven 3.9.16 · MySQL Community Server 8.0.45  
**Hardware:** AMD Ryzen 7 8845HS (8 cores, Radeon 780M) · 32 GB RAM · 1 TB SSD  

---

## 1. JDBC Batch Data Loader Proof (`MediaListBatchLoader.java`)

Implemented in `src/main/java/com/mediary/media/MediaListBatchLoader.java` using JDBC `PreparedStatement.addBatch()` / `executeBatch()` with batch size `500` inside a single controlled transaction (`autoCommit = false`, `commit()` on success, `rollback()` on failure).

| Table | Rows Inserted | Integrity Guarantees Verified |
|---|---:|---|
| `media` | 3,000 | `PK`, `ENUM('Movie','TV_Show','Book')`, `chk_average_rating` (`0..10`) |
| `movie` | 1,000 | `FK -> media`, `chk_movie_duration > 0` |
| `tv_show` | 1,000 | `FK -> media`, `chk_season_count > 0`, `chk_episode_count > 0` |
| `book` | 1,000 | `FK -> media`, `chk_page_count > 0` |
| `app_user` (synthetic curators) | 150 | `UNIQUE(username)`, `UNIQUE(email)` |
| `custom_list` | 1,500 | `FK -> app_user` (`ON DELETE CASCADE`) |
| `list_item` | 15,000 | Composite `PK(list_id, media_id)`, `FK -> custom_list`, `FK -> media` |
| **Total** | **22,650 rows** | **Elapsed time: `3,819 ms` (~5,931 rows/sec)** |

---

## 2. Disjoint + Total Specialization Audit & SQL Constraint Tests

Executed via `database/04_idil_view_and_analytics.sql` and verified automatically in `MediaListBatchLoaderTest`:

| Check | Expected | Measured Result |
|---|---:|---:|
| Total specialization audit (orphan `media` rows with no subtype) | 0 | **0** |
| Disjoint specialization audit (`media` present in >1 subtype table) | 0 | **0** |
| Type-mismatch audit (`media_type` vs populated subtype table) | 0 | **0** |
| Negative `CHECK`: `media.average_rating = 11.00` | Rejected | **Rejected (`DataAccessException`)** |
| Negative `CHECK`/`FK`: `movie.duration_minutes = 0` | Rejected | **Rejected (`DataAccessException`)** |
| Negative Composite `PK`: duplicate `(list_id, media_id)` in `list_item` | Rejected | **Rejected (`DuplicateKeyException` / HTTP `409`)** |
| Negative `FK`: non-existent `media_id = 999999999` in `list_item` | Rejected | **Rejected (`DataAccessException` / HTTP `404`)** |
| `ON DELETE CASCADE` on `media` delete | Subtype + `list_item` removed | **Verified (`0` rows remaining)** |
| `ON DELETE CASCADE` on `custom_list` delete | Associated `list_item` rows removed | **Verified (`0` rows remaining)** |
| `@Transactional` Admin create rollback on subtype failure | Zero orphan `media` row | **Verified (`0` orphan rows)** |

> **Architectural note (Section 7.1):** Foreign keys alone cannot enforce total+disjoint specialization in MySQL; `AdminMediaService` enforces atomic creation/update of `media` + exact matching subtype inside `@Transactional`, disallows `media_type` mutation on update (`400`), and the 3 SQL integrity audit queries in `database/04_idil_view_and_analytics.sql` verify database-level consistency.

---

## 3. SQL View & Two Non-Trivial Analytical Queries (`database/04_idil_view_and_analytics.sql`)

### View: `v_media_catalog_enriched`
Unifies `media` with all three disjoint subtype tables (`movie`, `tv_show`, `book`) via `LEFT JOIN` and aggregates `list_appearances` from `list_item`.

### Analytical Query 1 — Genre & Media Type Performance Leaderboard
- **SQL techniques used:** 5-table `JOIN` (`media`, `movie`, `tv_show`, `book`, `list_item`), `GROUP BY`, `HAVING COUNT(DISTINCT m.media_id) >= 5`, and window function `DENSE_RANK() OVER (PARTITION BY m.media_type ORDER BY AVG(m.average_rating) DESC, COUNT(li.list_id) DESC)`.
- **Sample verified output (Top 5 Movie genres):**
  1. `Movie` · `Documentary` — 54 titles · avg `7.93` · 246 list inclusions · rank `1`
  2. `Movie` · `Animation` — 64 titles · avg `7.64` · 355 list inclusions · rank `2`
  3. `Movie` · `Romance` — 70 titles · avg `7.59` · 341 list inclusions · rank `3`
  4. `Movie` · `Biography` — 54 titles · avg `7.48` · 281 list inclusions · rank `4`
  5. `Movie` · `Horror` — 67 titles · avg `7.46` · 374 list inclusions · rank `5`

### Analytical Query 2 — Most-Curated Above-Average Titles Across Custom Lists
- **SQL techniques used:** 4-table `JOIN` (`media`, `list_item`, `custom_list`, `app_user`), correlated subquery comparing each title's `average_rating` against its own `media_type` mean, `GROUP BY`, and `HAVING COUNT(DISTINCT u.user_id) >= 3`.
- **Sample verified output (Top 5):**
  1. `Shattered Signal #71` (`TV_Show`, `Romance`, avg `9.67`) — `27` lists · `27` distinct curators
  2. `Midnight Chronicle #317` (`TV_Show`, `Mystery`, avg `7.40`) — `25` lists · `23` distinct curators
  3. `Electric Meridian #530` (`TV_Show`, `Animation`, avg `9.50`) — `24` lists · `23` distinct curators
  4. `Eternal Signal #74` (`TV_Show`, `Historical`, avg `9.27`) — `23` lists · `23` distinct curators
  5. `Glass Mirage #352` (`Movie`, `Crime`, avg `9.05`) — `23` lists · `23` distinct curators

---

## 4. Index Performance Comparison (`database/05_idil_catalog_list_indexes.sql`)

Secondary indexes added for İdil's catalog and custom-list workloads:
1. `idx_media_type_genre_year_rating` on `media (media_type, genre, release_year, average_rating)`
2. `idx_list_item_media_list` on `list_item (media_id, list_id)`
3. `idx_custom_list_user_created` on `custom_list (user_id, created_at)`

### Measured `EXPLAIN ANALYZE` Before vs. After (on 3,003 `media` & 15,000 `list_item` rows)

| Query | Plan Before Index | Cost / Time Before | Plan After Index | Cost / Time After | Improvement |
|---|---|---:|---|---:|---:|
| **Catalog Filtered Browse** (`media_type`, `genre`, `release_year`, `average_rating`) | `Table scan on media` (3,003 rows scanned) | Cost `307` · **`2.41 ms`** | `Index range scan` using `idx_media_type_genre_year_rating` | Cost `14.7` · **`0.055 ms`** | **20.9× lower cost · 43.6× faster** |
| **List Curation Join** (`media ⋈ list_item ⋈ custom_list`) | `Table scan on m` + nested loop | Cost `4,261` · **`2.19 ms`** | `Index lookup` (`idx_media_type_genre_year_rating`) + `Covering index lookup` (`idx_list_item_media_list`) | Cost `193` · **`0.354 ms`** | **22.1× lower cost · 6.2× faster** |

#### Raw `EXPLAIN ANALYZE` Excerpts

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
```

---

## 5. Automated Endpoint & Security Test Matrix (İdil's Modules)

| Endpoint / Feature | Positive Test | Negative / Security Test | Automated Test Class |
|---|---|---|---|
| `GET /api/media` & `/api/media/filters` | Default list, `q`, `media_type`, `genre`, year range, `min_rating`, all 4 allowlist sorts, `limit`, subtype filters (`200`) | Invalid `media_type`, SQL-injection `sort`, `year_from > year_to`, non-numeric params, out-of-range `min_rating`/`limit` (`400`) | `MediaServiceTest`, `MediaControllerTest` |
| `GET /api/media/{id}` | Movie (`duration_minutes`/`director`), TV Show (`season_count`/`episode_count`), Book (`page_count`/`author`/`publisher`) (`200`) | Missing ID (`404`), non-numeric/non-positive ID (`400`) | `MediaServiceTest`, `MediaControllerTest` |
| `POST/PUT/DELETE /api/admin/media` | Admin create/update/delete across Movie, TV Show, Book (`201`/`200`/`204`), `ON DELETE CASCADE` | Guest (`401`), Standard user (`403`, DB unchanged), `media_type` change on PUT (`400`), missing CSRF (`403`), **subtype failure `@Transactional` ROLLBACK (0 orphans)** | `AdminMediaServiceTest`, `AdminMediaIntegrationTest` |
| `GET/POST/PUT/DELETE /api/lists` & `/items` | Owner CRUD, adding Movie+TV+Book (`201`), removing item (`204`), `ON DELETE CASCADE` on list delete | Guest (`401`), cross-user access across all 5 endpoints (`403`), duplicate media (`409`), non-existent media FK (`404`), blank list name (`400`) | `CustomListServiceTest`, `CustomListIntegrationTest` |
| Batch Loader, View, 2 Analytics, Indexes, Constraints | 22,650 rows batch loaded, 0 specialization violations, view + 2 analytical queries + index speedup verified | `CHECK`, Composite `PK`, and `FK` negative violations rejected by MySQL | `MediaListBatchLoaderTest` |
