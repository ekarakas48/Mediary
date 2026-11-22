package com.mediary.user;

import java.util.Locale;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;

@Service
public class DatabaseUserDetailsService implements UserDetailsService {

    private final JdbcTemplate jdbc;

    public DatabaseUserDetailsService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public UserDetails loadUserByUsername(String username)
            throws UsernameNotFoundException {

        String sql = """
            SELECT username, password_hash, role
            FROM app_user
            WHERE username = ?
            """;

        return jdbc.query(sql, rs -> {

            if (!rs.next()) {
                throw new UsernameNotFoundException(
                    "User not found"
                );
            }

            String dbUsername = rs.getString("username");
            String passwordHash = rs.getString("password_hash");
            String role = rs.getString("role");

            return User.withUsername(dbUsername)
                    .password(passwordHash)
                    .roles(role.toUpperCase(Locale.ROOT))
                    .build();
        }, username);
    }
}