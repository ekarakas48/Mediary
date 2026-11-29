package com.mediary.media;

import org.springframework.stereotype.Service;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

/**
 * JDBC Batch Data Loader for Idil's Media Catalog (Movie, TV_Show, Book)
 * and Custom Lists / List Items tables.
 *
 * Uses PreparedStatement.addBatch() + executeBatch() within controlled transactions
 * while preserving 100% disjoint + total specialization and PK/FK/UNIQUE integrity.
 */
@Service
public class MediaListBatchLoader {

    public static final String SYNTHETIC_TAG = "[SYNTHETIC_BATCH]";
    public static final String SYNTHETIC_EMAIL_DOMAIN = "@synthetic.mediary.local";
    private static final int BATCH_SIZE = 500;

    private static final String[] GENRES = {
            "Sci-Fi", "Drama", "Thriller", "Mystery", "Fantasy",
            "Crime", "Comedy", "Action", "Adventure", "Horror",
            "Historical", "Romance", "Animation", "Biography", "Documentary"
    };

    private static final String[] ADJECTIVES = {
            "Silent", "Midnight", "Velvet", "Crimson", "Electric",
            "Distant", "Glass", "Hollow", "Golden", "Frozen",
            "Shattered", "Lost", "Hidden", "Eternal", "Neon"
    };

    private static final String[] NOUNS = {
            "Horizon", "Echoes", "Labyrinth", "Archive", "Signal",
            "Meridian", "Chronicle", "Nocturne", "Mirage", "Odyssey",
            "Paradox", "Solstice", "Requiem", "Voyage", "Citadel"
    };

    private static final String[] DIRECTORS = {
            "Denis Villeneuve", "Sofia Coppola", "Bong Joon-ho", "Celine Sciamma",
            "Park Chan-wook", "Greta Gerwig", "Wong Kar-wai", "Aki Kaurismaki",
            "Yorgos Lanthimos", "Alfonso Cuaron", "Nuri Bilge Ceylan", "Chantal Akerman"
    };

    private static final String[] AUTHORS = {
            "Ursula K. Le Guin", "Octavia E. Butler", "Haruki Murakami", "Orhan Pamuk",
            "Italo Calvino", "Jorge Luis Borges", "Margaret Atwood", "Ted Chiang",
            "Elena Ferrante", "Kazuo Ishiguro", "Sabahattin Ali", "Donna Tartt"
    };

    private static final String[] PUBLISHERS = {
            "Penguin Classics", "Vintage Books", "Faber & Faber", "Tor Books",
            "New Directions", "Fitzcarraldo Editions", "Grove Press", "Can Yayinlari"
    };

    private static final String[] LIST_THEMES = {
            "Late Night Cinema", "Rainy Day Reads", "Mind-Bending Sci-Fi",
            "Comfort Rewatches", "Festival Picks", "Weekend Binge",
            "2026 Watchlist", "All-Time Classics", "Noir & Mystery", "Hidden Gems"
    };

    private final DataSource dataSource;

    public MediaListBatchLoader(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    public record BatchLoadReport(
            int mediaInserted,
            int moviesInserted,
            int tvShowsInserted,
            int booksInserted,
            int usersInserted,
            int listsInserted,
            int listItemsInserted,
            long elapsedMs
    ) {
    }

    public BatchLoadReport loadSyntheticData(int mediaCount, int userCount, int listsPerUser, int itemsPerList)
            throws SQLException {
        if (mediaCount <= 0 || userCount <= 0 || listsPerUser <= 0 || itemsPerList <= 0) {
            throw new IllegalArgumentException("All batch counts must be positive integers");
        }

        long startNanos = System.nanoTime();
        Random rng = new Random(3722026L);
        String runToken = Long.toString(System.nanoTime() % 1000000L);

        int moviesInserted = 0;
        int tvShowsInserted = 0;
        int booksInserted = 0;

        try (Connection conn = dataSource.getConnection()) {
            boolean previousAutoCommit = conn.getAutoCommit();
            conn.setAutoCommit(false);

            try {
                // 1. Batch insert media rows and collect generated IDs + types
                List<Long> mediaIds = new ArrayList<>(mediaCount);
                List<String> mediaTypes = new ArrayList<>(mediaCount);

                String insertMediaSql = """
                        INSERT INTO media (title, release_year, genre, summary, average_rating, total_vote_count, media_type)
                        VALUES (?, ?, ?, ?, ?, ?, ?)
                        """;

                try (PreparedStatement ps = conn.prepareStatement(insertMediaSql, Statement.RETURN_GENERATED_KEYS)) {
                    for (int i = 0; i < mediaCount; i++) {
                        String type = switch (i % 3) {
                            case 0 -> "Movie";
                            case 1 -> "TV_Show";
                            default -> "Book";
                        };
                        String title = ADJECTIVES[i % ADJECTIVES.length] + " "
                                + NOUNS[(i / ADJECTIVES.length) % NOUNS.length]
                                + " #" + (i + 1);
                        int year = 1965 + rng.nextInt(62); // 1965..2026
                        String genre = GENRES[rng.nextInt(GENRES.length)];
                        String summary = SYNTHETIC_TAG + " Synthetic " + type + " catalog entry in " + genre + ".";
                        BigDecimal avgRating = BigDecimal.valueOf(4.5 + (rng.nextDouble() * 5.4))
                                .setScale(2, RoundingMode.HALF_UP);
                        int votes = 5 + rng.nextInt(500);

                        ps.setString(1, title);
                        ps.setInt(2, year);
                        ps.setString(3, genre);
                        ps.setString(4, summary);
                        ps.setBigDecimal(5, avgRating);
                        ps.setInt(6, votes);
                        ps.setString(7, type);
                        ps.addBatch();
                        mediaTypes.add(type);

                        if ((i + 1) % BATCH_SIZE == 0 || i == mediaCount - 1) {
                            ps.executeBatch();
                            try (ResultSet keys = ps.getGeneratedKeys()) {
                                while (keys.next()) {
                                    mediaIds.add(keys.getLong(1));
                                }
                            }
                        }
                    }
                }

                // 2. Batch insert matching subtype rows (guarantees disjoint + total specialization)
                try (PreparedStatement psMovie = conn.prepareStatement(
                        "INSERT INTO movie (media_id, duration_minutes, director) VALUES (?, ?, ?)");
                     PreparedStatement psTv = conn.prepareStatement(
                             "INSERT INTO tv_show (media_id, season_count, episode_count) VALUES (?, ?, ?)");
                     PreparedStatement psBook = conn.prepareStatement(
                             "INSERT INTO book (media_id, page_count, author, publisher) VALUES (?, ?, ?, ?)")) {

                    int movieBatch = 0;
                    int tvBatch = 0;
                    int bookBatch = 0;

                    for (int i = 0; i < mediaIds.size(); i++) {
                        long mediaId = mediaIds.get(i);
                        String type = mediaTypes.get(i);
                        switch (type) {
                            case "Movie" -> {
                                psMovie.setLong(1, mediaId);
                                psMovie.setInt(2, 80 + rng.nextInt(115)); // 80..194 min
                                psMovie.setString(3, DIRECTORS[rng.nextInt(DIRECTORS.length)]);
                                psMovie.addBatch();
                                moviesInserted++;
                                if (++movieBatch % BATCH_SIZE == 0) {
                                    psMovie.executeBatch();
                                }
                            }
                            case "TV_Show" -> {
                                int seasons = 1 + rng.nextInt(8);
                                int episodes = seasons * (6 + rng.nextInt(11));
                                psTv.setLong(1, mediaId);
                                psTv.setInt(2, seasons);
                                psTv.setInt(3, episodes);
                                psTv.addBatch();
                                tvShowsInserted++;
                                if (++tvBatch % BATCH_SIZE == 0) {
                                    psTv.executeBatch();
                                }
                            }
                            case "Book" -> {
                                psBook.setLong(1, mediaId);
                                psBook.setInt(2, 140 + rng.nextInt(620)); // 140..759 pages
                                psBook.setString(3, AUTHORS[rng.nextInt(AUTHORS.length)]);
                                psBook.setString(4, PUBLISHERS[rng.nextInt(PUBLISHERS.length)]);
                                psBook.addBatch();
                                booksInserted++;
                                if (++bookBatch % BATCH_SIZE == 0) {
                                    psBook.executeBatch();
                                }
                            }
                            default -> throw new IllegalStateException("Unexpected type: " + type);
                        }
                    }

                    if (movieBatch % BATCH_SIZE != 0) psMovie.executeBatch();
                    if (tvBatch % BATCH_SIZE != 0) psTv.executeBatch();
                    if (bookBatch % BATCH_SIZE != 0) psBook.executeBatch();
                }

                // 3. Batch insert synthetic curator users for custom lists
                List<Long> userIds = new ArrayList<>(userCount);
                String insertUserSql = """
                        INSERT INTO app_user (username, email, password_hash, role)
                        VALUES (?, ?, ?, 'Standard')
                        """;
                try (PreparedStatement ps = conn.prepareStatement(insertUserSql, Statement.RETURN_GENERATED_KEYS)) {
                    for (int u = 0; u < userCount; u++) {
                        String uname = "syn_curator_" + runToken + "_" + (u + 1);
                        ps.setString(1, uname);
                        ps.setString(2, uname + SYNTHETIC_EMAIL_DOMAIN);
                        ps.setString(3, "$2a$10$syntheticPlaceholderHash00000000000000000000000000000");
                        ps.addBatch();
                        if ((u + 1) % BATCH_SIZE == 0 || u == userCount - 1) {
                            ps.executeBatch();
                            try (ResultSet keys = ps.getGeneratedKeys()) {
                                while (keys.next()) {
                                    userIds.add(keys.getLong(1));
                                }
                            }
                        }
                    }
                }

                // 4. Batch insert custom_list rows
                int totalLists = userCount * listsPerUser;
                List<Long> listIds = new ArrayList<>(totalLists);
                String insertListSql = "INSERT INTO custom_list (user_id, list_name, description) VALUES (?, ?, ?)";
                try (PreparedStatement ps = conn.prepareStatement(insertListSql, Statement.RETURN_GENERATED_KEYS)) {
                    int idx = 0;
                    for (long userId : userIds) {
                        for (int l = 0; l < listsPerUser; l++) {
                            String theme = LIST_THEMES[(idx + l) % LIST_THEMES.length];
                            ps.setLong(1, userId);
                            ps.setString(2, theme + " #" + (l + 1));
                            ps.setString(3, SYNTHETIC_TAG + " Curated collection by user " + userId);
                            ps.addBatch();
                            idx++;
                            if (idx % BATCH_SIZE == 0 || idx == totalLists) {
                                ps.executeBatch();
                                try (ResultSet keys = ps.getGeneratedKeys()) {
                                    while (keys.next()) {
                                        listIds.add(keys.getLong(1));
                                    }
                                }
                            }
                        }
                    }
                }

                // 5. Batch insert list_item rows honoring composite PK (list_id, media_id)
                int effectiveItemsPerList = Math.min(itemsPerList, mediaIds.size());
                int listItemsInserted = 0;
                String insertItemSql = "INSERT INTO list_item (list_id, media_id) VALUES (?, ?)";
                try (PreparedStatement ps = conn.prepareStatement(insertItemSql)) {
                    for (long listId : listIds) {
                        Set<Long> chosen = new HashSet<>(effectiveItemsPerList * 2);
                        while (chosen.size() < effectiveItemsPerList) {
                            // Bias slightly toward first 20% of titles so realistic popularity clusters emerge
                            int pickIdx = rng.nextDouble() < 0.45
                                    ? rng.nextInt(Math.max(1, mediaIds.size() / 5))
                                    : rng.nextInt(mediaIds.size());
                            long mediaId = mediaIds.get(pickIdx);
                            if (chosen.add(mediaId)) {
                                ps.setLong(1, listId);
                                ps.setLong(2, mediaId);
                                ps.addBatch();
                                listItemsInserted++;
                                if (listItemsInserted % BATCH_SIZE == 0) {
                                    ps.executeBatch();
                                }
                            }
                        }
                    }
                    if (listItemsInserted % BATCH_SIZE != 0) {
                        ps.executeBatch();
                    }
                }

                conn.commit();
                long elapsedMs = (System.nanoTime() - startNanos) / 1_000_000L;
                return new BatchLoadReport(
                        mediaIds.size(),
                        moviesInserted,
                        tvShowsInserted,
                        booksInserted,
                        userIds.size(),
                        listIds.size(),
                        listItemsInserted,
                        elapsedMs
                );
            } catch (Exception ex) {
                conn.rollback();
                throw ex;
            } finally {
                conn.setAutoCommit(previousAutoCommit);
            }
        }
    }

    /**
     * Removes only synthetic rows created by this loader (via ON DELETE CASCADE on media and app_user),
     * leaving original demo seed items and real user accounts completely intact.
     */
    public int cleanupSyntheticData() throws SQLException {
        try (Connection conn = dataSource.getConnection()) {
            boolean previousAutoCommit = conn.getAutoCommit();
            conn.setAutoCommit(false);
            try {
                int removed = 0;
                try (PreparedStatement ps = conn.prepareStatement(
                        "DELETE FROM custom_list WHERE description LIKE ?")) {
                    ps.setString(1, SYNTHETIC_TAG + "%");
                    removed += ps.executeUpdate();
                }
                try (PreparedStatement ps = conn.prepareStatement(
                        "DELETE FROM app_user WHERE email LIKE ?")) {
                    ps.setString(1, "%" + SYNTHETIC_EMAIL_DOMAIN);
                    removed += ps.executeUpdate();
                }
                try (PreparedStatement ps = conn.prepareStatement(
                        "DELETE FROM media WHERE summary LIKE ?")) {
                    ps.setString(1, SYNTHETIC_TAG + "%");
                    removed += ps.executeUpdate();
                }
                conn.commit();
                return removed;
            } catch (Exception ex) {
                conn.rollback();
                throw ex;
            } finally {
                conn.setAutoCommit(previousAutoCommit);
            }
        }
    }
}
