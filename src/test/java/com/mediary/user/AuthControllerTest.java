package com.mediary.user;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import org.springframework.dao.DuplicateKeyException;

import org.springframework.jdbc.core.PreparedStatementCreator;
import org.springframework.jdbc.support.KeyHolder;

import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.junit.jupiter.api.AfterEach;

import java.util.List;

class AuthControllerTest {

    private JdbcTemplate jdbc;
    private PasswordEncoder passwordEncoder;
    private AuthController authController;
    private AuthenticationManager authenticationManager;
    private CurrentUserService currentUserService;

    @BeforeEach
    void setUp() {
    
        jdbc = mock(JdbcTemplate.class);
        passwordEncoder = mock(PasswordEncoder.class);
    
        currentUserService = mock(CurrentUserService.class);
    
        authenticationManager = mock(AuthenticationManager.class);
    
        authController = new AuthController(
                jdbc,
                passwordEncoder,
                currentUserService,
                authenticationManager
        );
    }

    @Test
    void shouldLoginSuccessfully() {
    
        LoginRequest request = new LoginRequest(
                "testuser",
                "Password123"
        );
    
        MockHttpServletRequest httpRequest =
                new MockHttpServletRequest();
    
        MockHttpServletResponse httpResponse =
                new MockHttpServletResponse();
    
        Authentication authentication =
                new UsernamePasswordAuthenticationToken(
                        "testuser",
                        null,
                        List.of(new SimpleGrantedAuthority("ROLE_STANDARD"))
                );
    
        when(authenticationManager.authenticate(
                any(UsernamePasswordAuthenticationToken.class)
        )).thenReturn(authentication);
    
        when(currentUserService.getCurrentUserId())
                .thenReturn(1L);
    
        when(currentUserService.isAdmin())
                .thenReturn(false);
    
        ResponseEntity<?> response = authController.login(
                request,
                httpRequest,
                httpResponse
        );
    
        // HTTP 200 kontrolü
        assertEquals(
                HttpStatus.OK,
                response.getStatusCode()
        );
    
        // JSON içeriği
        Map<?, ?> body = (Map<?, ?>) response.getBody();
    
        assertNotNull(body);
        assertEquals(1L, body.get("user_id"));
        assertEquals("testuser", body.get("username"));
        assertEquals("Standard", body.get("role"));
    
        // Session oluşturulmuş mu?
        assertNotNull(httpRequest.getSession(false));
    
        // Authentication bilgisi session'a kaydedilmiş mi?
        SecurityContext savedContext =
                (SecurityContext) httpRequest.getSession(false)
                        .getAttribute(
                                HttpSessionSecurityContextRepository
                                        .SPRING_SECURITY_CONTEXT_KEY
                        );
    
        assertNotNull(savedContext);
        assertEquals(
                "testuser",
                savedContext.getAuthentication().getName()
        );
    
        verify(authenticationManager).authenticate(
                any(UsernamePasswordAuthenticationToken.class)
        );
    }

    @Test
    void shouldRejectInvalidEmail() {

        RegisterRequest request = new RegisterRequest(
                "testuser",
                "invalid@email",
                "Password123"
        );

        ResponseEntity<?> response =
                authController.register(request);

        assertEquals(
                HttpStatus.BAD_REQUEST,
                response.getStatusCode()
        );

        verifyNoInteractions(jdbc);
        verifyNoInteractions(passwordEncoder);
    }

    @Test
    void shouldRegisterValidUser() {

        RegisterRequest request = new RegisterRequest(
                "newuser",
                "newuser@example.com",
                "Password123"
        );

        when(passwordEncoder.encode("Password123"))
                .thenReturn("mocked-bcrypt-hash");

        when(jdbc.update(
                any(PreparedStatementCreator.class),
                any(KeyHolder.class)
        )).thenAnswer(invocation -> {

            KeyHolder keyHolder = invocation.getArgument(1);

            keyHolder.getKeyList().add(
                    Map.of("GENERATED_KEY", 5L)
            );

            return 1;
        });

        ResponseEntity<?> response =
                authController.register(request);

        assertEquals(
                HttpStatus.CREATED,
                response.getStatusCode()
        );

        verify(passwordEncoder).encode("Password123");

        verify(jdbc).update(
                any(PreparedStatementCreator.class),
                any(KeyHolder.class)
        );

        Map<?, ?> body = (Map<?, ?>) response.getBody();

        assertNotNull(body);
        assertEquals(5L, body.get("user_id"));
        assertEquals("newuser", body.get("username"));
        assertEquals("Standard", body.get("role"));
    }

    @Test
    void shouldRejectShortPassword() {

        RegisterRequest request = new RegisterRequest(
                "newuser",
                "newuser@example.com",
                "123"
        );

        ResponseEntity<?> response =
                authController.register(request);

        assertEquals(
                HttpStatus.BAD_REQUEST,
                response.getStatusCode()
        );

        verifyNoInteractions(jdbc);
        verifyNoInteractions(passwordEncoder);
    }

    @Test
    void shouldRejectDuplicateUsername() {

        RegisterRequest request = new RegisterRequest(
                "existinguser",
                "newemail@example.com",
                "Password123"
        );

        when(passwordEncoder.encode("Password123"))
                .thenReturn("mocked-bcrypt-hash");

        
        when(jdbc.update(
                any(PreparedStatementCreator.class),
                any(KeyHolder.class)
        )).thenThrow(new DuplicateKeyException("Duplicate username"));

        ResponseEntity<?> response =
                authController.register(request);

        assertEquals(
                HttpStatus.CONFLICT,
                response.getStatusCode()
        );

        assertEquals(
                "Username or email already exists",
                ((Map<?, ?>) response.getBody()).get("error")
        );
    }

    @Test
    void shouldRejectDuplicateEmail() {

        RegisterRequest request = new RegisterRequest(
                "anotheruser",
                "existing@example.com",
                "Password123"
        );

        when(passwordEncoder.encode("Password123"))
                .thenReturn("mocked-bcrypt-hash");

        when(jdbc.update(
                any(PreparedStatementCreator.class),
                any(KeyHolder.class)
        )).thenThrow(new DuplicateKeyException("Duplicate username"));

        ResponseEntity<?> response =
                authController.register(request);

        assertEquals(
                HttpStatus.CONFLICT,
                response.getStatusCode()
        );

        assertEquals(
                "Username or email already exists",
                ((Map<?, ?>) response.getBody()).get("error")
        );
    }

    @Test
    void shouldRejectInvalidLogin() {

        LoginRequest request = new LoginRequest(
                    "testuser",
                    "WrongPassword123"
            );

            HttpServletRequest httpRequest =
                    mock(HttpServletRequest.class);

            HttpServletResponse httpResponse =
                    mock(HttpServletResponse.class);

            when(authenticationManager.authenticate(
                    any(UsernamePasswordAuthenticationToken.class)
            )).thenThrow(
                    new BadCredentialsException("Invalid credentials")
            );

            ResponseEntity<?> response = authController.login(
                    request,
                    httpRequest,
                    httpResponse
            );

            assertEquals(
                    HttpStatus.UNAUTHORIZED,
                    response.getStatusCode()
            );

            assertEquals(
                    "Invalid username or password",
                    ((Map<?, ?>) response.getBody()).get("error")
            );

            verify(authenticationManager).authenticate(
                    any(UsernamePasswordAuthenticationToken.class)
            );

            verifyNoInteractions(httpResponse);
        }

        @AfterEach
        void tearDown() {
            SecurityContextHolder.clearContext();
        }
}