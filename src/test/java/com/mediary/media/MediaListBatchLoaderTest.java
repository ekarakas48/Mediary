package com.mediary.media;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
class MediaListBatchLoaderTest {

    @Autowired
    private MediaListBatchLoader batchLoader;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void shouldBatchLoadVerifyIntegrityRunAnalyticsBenchmarkIndexesAndCheckConstraints() throws Exception {
        try {
            // 1. Ensure clean starting state for synthetic data
            batchLoader.cleanupSyntheticData();

            // 2. Batch load 3,000 media (1,000 each subtype) + 150 users + 1,500 lists + 15,000 list items
            MediaListBatchLoader.BatchLoadReport report = batchLoader.loadSyntheticData(3000, 150, 10, 10);

            System.out.println("=== IDIL BATCH LOAD REPORT ===");
            System.out.println(report);

            assertEquals(3000, report.mediaInserted());
            assertEquals(1000, report.moviesInserted());
            assertEquals(1000, report.tvShowsInserted());
            assertEquals(1000, report.booksInserted());
            assertEquals(150, report.usersInserted());
            assertEquals(1500, report.listsInserted());
            assertEquals(15000, report.listItemsInserted());

            // 3. Disjoint + Total Specialization Integrity Audit (must all be 0)
            Integer orphanCount = jdbc.queryForObject("""
                    SELECT COUNT(*)
                    FROM media m
                    LEFT JOIN movie mv ON mv.media_id = m.media_id
                    LEFT JOIN tv_show tv ON tv.media_id = m.media_id
                    LEFT JOIN book b ON b.media_id = m.media_id
                    WHERE mv.media_id IS NULL AND tv.media_id IS NULL AND b.media_id IS NULL
                    """, Integer.class);
            Integer multiSubtypeCount = jdbc.queryForObject("""
                    SELECT COUNT(*)
                    FROM media m
                    LEFT JOIN movie mv ON mv.media_id = m.media_id
                    LEFT JOIN tv_show tv ON tv.media_id = m.media_id
                    LEFT JOIN book b ON b.media_id = m.media_id
                    WHERE ((mv.media_id IS NOT NULL) + (tv.media_id IS NOT NULL) + (b.media_id IS NOT NULL)) > 1
                    """, Integer.class);
            Integer typeMismatchCount = jdbc.queryForObject("""
                    SELECT COUNT(*)
                    FROM media m
                    LEFT JOIN movie mv ON mv.media_id = m.media_id
                    LEFT JOIN tv_show tv ON tv.media_id = m.media_id
                    LEFT JOIN book b ON b.media_id = m.media_id
                    WHERE (m.media_type = 'Movie'   AND (mv.media_id IS NULL OR tv.media_id IS NOT NULL OR b.media_id IS NOT NULL))
                       OR (m.media_type = 'TV_Show' AND (tv.media_id IS NULL OR mv.media_id IS NOT NULL OR b.media_id IS NOT NULL))
                       OR (m.media_type = 'Book'    AND (b.media_id  IS NULL OR mv.media_id IS NOT NULL OR tv.media_id IS NOT NULL))
                    """, Integer.class);

            assertEquals(0, orphanCount, "Total specialization audit must find 0 orphan media rows");
            assertEquals(0, multiSubtypeCount, "Disjoint specialization audit must find 0 overlapping subtype rows");
            assertEquals(0, typeMismatchCount, "Type-mismatch audit must find 0 mismatched subtype rows");

            // 4. Create & verify Idil's SQL VIEW
            jdbc.execute("""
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
                    ) lc ON lc.media_id = m.media_id
                    """);

            List<Map<String, Object>> viewSample = jdbc.queryForList(
                    "SELECT media_id, title, media_type, list_appearances FROM v_media_catalog_enriched ORDER BY list_appearances DESC LIMIT 5"
            );
            assertEquals(5, viewSample.size());

            // 5. Execute Analytical Query 1 (5-table JOIN + GROUP BY/HAVING + Window DENSE_RANK)
            List<Map<String, Object>> q1Rows = jdbc.queryForList("""
                    SELECT
                        m.media_type,
                        m.genre,
                        COUNT(DISTINCT m.media_id) AS title_count,
                        ROUND(AVG(m.average_rating), 2) AS avg_genre_rating,
                        COUNT(li.list_id) AS total_list_inclusions,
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
                    ORDER BY m.media_type ASC, genre_rank_in_type ASC
                    """);
            assertFalse(q1Rows.isEmpty(), "Analytical Query 1 should return ranked genres across all 3 media types");
            System.out.println("=== ANALYTICAL QUERY 1 TOP 5 ===");
            q1Rows.stream().limit(5).forEach(System.out::println);

            // 6. Execute Analytical Query 2 (4-table JOIN + Correlated Subquery + GROUP BY/HAVING)
            List<Map<String, Object>> q2Rows = jdbc.queryForList("""
                    SELECT
                        m.media_id,
                        m.title,
                        m.media_type,
                        m.genre,
                        m.average_rating,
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
                    GROUP BY m.media_id, m.title, m.media_type, m.genre, m.average_rating
                    HAVING COUNT(DISTINCT u.user_id) >= 3
                    ORDER BY distinct_curators DESC, list_count DESC, m.average_rating DESC
                    LIMIT 10
                    """);
            assertFalse(q2Rows.isEmpty(), "Analytical Query 2 should return curated above-average titles");
            System.out.println("=== ANALYTICAL QUERY 2 TOP 5 ===");
            q2Rows.stream().limit(5).forEach(System.out::println);

            // 7. Before vs After Index EXPLAIN ANALYZE comparison
            // Drop the non-FK catalog secondary index cleanly on every run for repeatable before/after benchmarking
            dropIndexIfExists("media", "idx_media_type_genre_year_rating");
            jdbc.execute("ANALYZE TABLE media, list_item, custom_list");

            String catalogBenchmarkSql = """
                    EXPLAIN ANALYZE
                    SELECT media_id, title, release_year, genre, media_type, average_rating
                    FROM media
                    WHERE media_type = 'Movie' AND genre = 'Sci-Fi'
                      AND release_year >= 2000 AND average_rating >= 7.00
                    ORDER BY average_rating DESC
                    LIMIT 50
                    """;
            String listLookupBenchmarkSql = """
                    EXPLAIN ANALYZE
                    SELECT m.media_id, m.title, COUNT(DISTINCT cl.list_id) AS list_count
                    FROM media m
                    JOIN list_item li ON li.media_id = m.media_id
                    JOIN custom_list cl ON cl.list_id = li.list_id
                    WHERE m.media_type = 'Movie' AND m.genre = 'Sci-Fi' AND m.average_rating >= 8.00
                    GROUP BY m.media_id, m.title
                    ORDER BY list_count DESC
                    LIMIT 20
                    """;

            String beforeCatalogPlan = jdbc.queryForObject(catalogBenchmarkSql, String.class);
            String beforeListPlan = jdbc.queryForObject(listLookupBenchmarkSql, String.class);

            createIndexIfMissing("media", "idx_media_type_genre_year_rating",
                    "CREATE INDEX idx_media_type_genre_year_rating ON media (media_type, genre, release_year, average_rating)");
            createIndexIfMissing("list_item", "idx_list_item_media_list",
                    "CREATE INDEX idx_list_item_media_list ON list_item (media_id, list_id)");
            createIndexIfMissing("custom_list", "idx_custom_list_user_created",
                    "CREATE INDEX idx_custom_list_user_created ON custom_list (user_id, created_at)");
            jdbc.execute("ANALYZE TABLE media, list_item, custom_list");

            String afterCatalogPlan = jdbc.queryForObject(catalogBenchmarkSql, String.class);
            String afterListPlan = jdbc.queryForObject(listLookupBenchmarkSql, String.class);

            System.out.println("=== EXPLAIN ANALYZE CATALOG (BEFORE INDEX) ===\n" + beforeCatalogPlan);
            System.out.println("=== EXPLAIN ANALYZE CATALOG (AFTER INDEX) ===\n" + afterCatalogPlan);
            System.out.println("=== EXPLAIN ANALYZE LIST JOIN (BEFORE INDEX) ===\n" + beforeListPlan);
            System.out.println("=== EXPLAIN ANALYZE LIST JOIN (AFTER INDEX) ===\n" + afterListPlan);

            assertTrue(afterCatalogPlan.contains("idx_media_type_genre_year_rating"),
                    "Catalog query should use idx_media_type_genre_year_rating after index creation");
            assertTrue(afterListPlan.contains("idx_media_type_genre_year_rating")
                            || afterListPlan.contains("idx_list_item_media_list"),
                    "List join query should leverage the newly created secondary indexes");

            // 8. Negative SQL Constraint Proofs (CHECK, Composite PK, FK)
            assertThrows(DataAccessException.class, () ->
                    jdbc.update("INSERT INTO media (title, average_rating, media_type) VALUES ('Bad Rating', 11.00, 'Movie')"),
                    "CHECK constraint chk_average_rating must reject rating > 10"
            );
            assertThrows(DataAccessException.class, () ->
                    jdbc.update("INSERT INTO movie (media_id, duration_minutes, director) VALUES (999999999, 0, 'Bad')"),
                    "CHECK/FK constraint must reject duration_minutes <= 0"
            );
            Long sampleListId = jdbc.queryForObject("SELECT MIN(list_id) FROM custom_list", Long.class);
            Long sampleMediaId = jdbc.queryForObject(
                    "SELECT media_id FROM list_item WHERE list_id = ? LIMIT 1", Long.class, sampleListId);
            assertThrows(DuplicateKeyException.class, () ->
                    jdbc.update("INSERT INTO list_item (list_id, media_id) VALUES (?, ?)", sampleListId, sampleMediaId),
                    "Composite PK (list_id, media_id) must reject duplicate list item"
            );
            assertThrows(DataAccessException.class, () ->
                    jdbc.update("INSERT INTO list_item (list_id, media_id) VALUES (?, 999999999)", sampleListId),
                    "FK fk_item_media must reject non-existent media_id"
            );
        } finally {
            batchLoader.cleanupSyntheticData();
        }
    }

    private void dropIndexIfExists(String tableName, String indexName) {
        if (indexExists(tableName, indexName)) {
            jdbc.execute("DROP INDEX " + indexName + " ON " + tableName);
        }
    }

    private void createIndexIfMissing(String tableName, String indexName, String createDdl) {
        if (!indexExists(tableName, indexName)) {
            jdbc.execute(createDdl);
        }
    }

    private boolean indexExists(String tableName, String indexName) {
        Integer exists = jdbc.queryForObject("""
                SELECT COUNT(*)
                FROM information_schema.STATISTICS
                WHERE TABLE_SCHEMA = DATABASE()
                  AND TABLE_NAME = ?
                  AND INDEX_NAME = ?
                """, Integer.class, tableName, indexName);
        return exists != null && exists > 0;
    }
}
