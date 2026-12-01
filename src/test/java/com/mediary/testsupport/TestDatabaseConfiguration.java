package com.mediary.testsupport;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;

import java.sql.SQLException;

@TestConfiguration(proxyBeanMethods = false)
class TestDatabaseConfiguration {
    private static final String DATABASE = "mediary_test_db";
    private static final String USER = "mediary_test_user";

    @Bean
    HikariDataSource dataSource() throws SQLException {
        String password = System.getenv("MEDIARY_TEST_DB_PASSWORD");
        if (password == null || password.isBlank()) {
            throw new IllegalStateException("MEDIARY_TEST_DB_PASSWORD is required for database tests");
        }
        String portSetting = System.getenv().getOrDefault("MEDIARY_TEST_DB_PORT", "33317");
        if (!portSetting.matches("[0-9]{1,5}")) {
            throw new IllegalStateException("Invalid MEDIARY_TEST_DB_PORT");
        }
        int port = Integer.parseInt(portSetting);
        if (port < 1 || port > 65535) {
            throw new IllegalStateException("Invalid MEDIARY_TEST_DB_PORT");
        }

        // A test-specific bean bypasses the development URL, username, and external Spring overrides.
        var settings = new HikariConfig();
        settings.setJdbcUrl("jdbc:mysql://127.0.0.1:" + port + "/" + DATABASE);
        settings.addDataSourceProperty("sslMode", "DISABLED");
        settings.addDataSourceProperty("allowPublicKeyRetrieval", "true");
        settings.addDataSourceProperty("connectionTimeZone", "UTC");
        settings.setUsername(USER);
        settings.setPassword(password);

        var source = new HikariDataSource(settings);
        try (var connection = source.getConnection();
             var statement = connection.createStatement();
             var result = statement.executeQuery("SELECT DATABASE(), SUBSTRING_INDEX(CURRENT_USER(), '@', 1)")) {
            if (!result.next() || !DATABASE.equals(result.getString(1)) || !USER.equals(result.getString(2))) {
                throw new IllegalStateException("Database tests require mediary_test_db and mediary_test_user");
            }
            return source;
        } catch (SQLException | RuntimeException failure) {
            source.close();
            throw failure;
        }
    }
}
