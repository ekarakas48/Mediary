package com.mediary.user;

import java.net.URI;
import java.util.Map;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.bind.annotation.*;

import java.util.List;

import java.util.Locale;
import java.util.regex.Pattern;

import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import java.sql.PreparedStatement;
import java.sql.Statement;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.authentication.session.ChangeSessionIdAuthenticationStrategy;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final JdbcTemplate jdbc;
    private final PasswordEncoder passwordEncoder;
    private final CurrentUserService currentUserService;
    private final AuthenticationManager authenticationManager;
    private final HttpSessionSecurityContextRepository securityContextRepository =
            new HttpSessionSecurityContextRepository();

    public AuthController(
            JdbcTemplate jdbc,
            PasswordEncoder passwordEncoder,
            CurrentUserService currentUserService,
            AuthenticationManager authenticationManager) {

        this.jdbc = jdbc;
        this.passwordEncoder = passwordEncoder;
        this.currentUserService = currentUserService;
        this.authenticationManager = authenticationManager;
    }

    @PostMapping("/register")
    public ResponseEntity<?> register(@RequestBody RegisterRequest request) {

        if (request == null ||
            request.username() == null ||
            request.email() == null ||
            request.password() == null) {

            return ResponseEntity.badRequest()
                    .body(Map.of("error", "Missing required fields"));
        }

        String username = request.username().trim();
        String email = request.email().trim().toLowerCase(Locale.ROOT);
        String password = request.password();

        // Username validation
        if (!username.matches("^[a-zA-Z0-9_]{3,50}$")) {
            return ResponseEntity.badRequest()
                    .body(Map.of(
                        "error",
                        "Username must be 3-50 characters and contain only letters, numbers or underscores"
                    ));
        }

        // Email validation
        String emailRegex =
                "^[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$";

        if (email.length() > 255 ||
            !Pattern.matches(emailRegex, email)) {

            return ResponseEntity.badRequest()
                    .body(Map.of("error", "Invalid email address"));
        }

        // Password validation
        if (password.length() < 8 || password.length() > 72) {
            return ResponseEntity.badRequest()
                    .body(Map.of(
                        "error",
                        "Password must be between 8 and 72 characters"
                    ));
        }

        String hash = passwordEncoder.encode(password);

        KeyHolder keyHolder = new GeneratedKeyHolder();

        try {
            jdbc.update(connection -> {
                PreparedStatement ps = connection.prepareStatement(
                    """
                    INSERT INTO app_user
                        (username, email, password_hash, role)
                    VALUES (?, ?, ?, 'Standard')
                    """,
                    Statement.RETURN_GENERATED_KEYS
                );

                ps.setString(1, username);
                ps.setString(2, email);
                ps.setString(3, hash);

                return ps;
            }, keyHolder);

        } catch (DuplicateKeyException ex) {
            return ResponseEntity.status(HttpStatus.CONFLICT)
                    .body(Map.of(
                        "error", "Username or email already exists"
                    ));
        }

        Number generatedId = keyHolder.getKey();

        if (generatedId == null) {
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(Map.of("error", "Could not retrieve user ID"));
        }

        return ResponseEntity.status(HttpStatus.CREATED)
                .body(Map.of(
                    "user_id", generatedId.longValue(),
                    "username", username,
                    "role", "Standard"
                ));
    }

    @PostMapping("/login")
    public ResponseEntity<?> login(
            @RequestBody LoginRequest request,
            HttpServletRequest httpRequest,
            HttpServletResponse httpResponse) {
            
        if (request == null ||
                request.username() == null ||
                request.password() == null) {
                
            return ResponseEntity.badRequest()
                    .body(Map.of(
                            "error", "Missing username or password"
                    ));
        }
    
        try {
            // 1. Kullanıcının kimlik bilgilerini doğrula
            Authentication authentication =
                    authenticationManager.authenticate(
                            new UsernamePasswordAuthenticationToken(
                                    request.username(),
                                    request.password()
                            )
                    );
    
            // 2. Session fixation saldırılarına karşı session ID'yi değiştir
            new ChangeSessionIdAuthenticationStrategy()
                    .onAuthentication(
                            authentication,
                            httpRequest,
                            httpResponse
                    );
    
            // 3. Başarılı Authentication bilgisini SecurityContext'e yerleştir
            SecurityContext context =
                    SecurityContextHolder.createEmptyContext();
    
            context.setAuthentication(authentication);
            SecurityContextHolder.setContext(context);
    
            // 4. SecurityContext'i HTTP session'a kaydet
            securityContextRepository.saveContext(
                    context,
                    httpRequest,
                    httpResponse
            );
    
            // 5. Giriş yapan kullanıcının bilgilerini al
            long userId = currentUserService.getCurrentUserId();
            boolean admin = currentUserService.isAdmin();
    
            // 6. API sözleşmesine uygun JSON döndür
            return ResponseEntity.ok(Map.of(
                    "user_id", userId,
                    "username", authentication.getName(),
                    "role", admin ? "Admin" : "Standard"
            ));
    
        } catch (AuthenticationException ex) {
        
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(Map.of(
                            "error", "Invalid username or password"
                    ));
        }
    }

    @GetMapping("/me")
    public ResponseEntity<?> currentUser(
            org.springframework.security.core.Authentication authentication) {

        if (authentication == null ||
            !authentication.isAuthenticated()) {

            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(Map.of("error", "Not authenticated"));
        }

        long userId = currentUserService.getCurrentUserId();
        boolean admin = currentUserService.isAdmin();

        String email = jdbc.queryForObject(
                "SELECT email FROM app_user WHERE user_id = ?",
                String.class,
                userId
        );

        return ResponseEntity.ok(Map.of(
                "user_id", userId,
                "username", authentication.getName(),
                "email", email,
                "role", admin ? "Admin" : "Standard",
                "authenticated", true
        ));
    }
}