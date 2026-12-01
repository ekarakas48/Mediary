package com.mediary.config;

import jakarta.servlet.http.HttpServletResponse;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.config.annotation.authentication.configuration.AuthenticationConfiguration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.AccessDeniedHandlerImpl;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.AntPathRequestMatcher;
import org.springframework.security.web.util.matcher.OrRequestMatcher;

@Configuration
public class SecurityConfig {

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    public AuthenticationManager authenticationManager(
            AuthenticationConfiguration configuration) throws Exception {

        return configuration.getAuthenticationManager();
    }

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http)
            throws Exception {

        var paths = PathPatternRequestMatcher.withDefaults();
        var reviewApi = new OrRequestMatcher(paths.matcher("/api/reviews/**"), paths.matcher("/api/library"));
        var defaultAccessDeniedHandler = new AccessDeniedHandlerImpl();

        http
            .authorizeHttpRequests(auth -> auth

                .requestMatchers(
                    "/",
                    "/login",
                    "/register",
                    "/css/**",
                    "/js/**",
                    "/images/**"
                ).permitAll()

                .requestMatchers(
                    HttpMethod.GET,
                    "/api/media",
                    "/api/media/**"
                ).permitAll()

                .requestMatchers(
                    "/api/auth/register",
                    "/api/auth/login"
                ).permitAll()

                .requestMatchers("/api/admin/**")
                    .hasRole("ADMIN")

                .anyRequest()
                    .authenticated()
            )

            // API isteklerinde giriş yapılmamışsa 401 JSON döndür
            .exceptionHandling(ex -> ex
                .accessDeniedHandler((request, response, denied) -> {
                    if (!reviewApi.matches(request)) {
                        defaultAccessDeniedHandler.handle(request, response, denied);
                        return;
                    }
                    // The CSRF filter can reject a guest write before the authorization filter runs.
                    var authentication = SecurityContextHolder.getContext().getAuthentication();
                    boolean guest = authentication == null || !authentication.isAuthenticated()
                            || authentication instanceof AnonymousAuthenticationToken;
                    response.setStatus(guest ? HttpServletResponse.SC_UNAUTHORIZED : HttpServletResponse.SC_FORBIDDEN);
                    response.setContentType("application/json");
                    response.setCharacterEncoding("UTF-8");
                    response.getWriter().write(guest
                            ? "{\"error\":\"UNAUTHORIZED\",\"message\":\"Login required\"}"
                            : "{\"error\":\"FORBIDDEN\",\"message\":\"Request forbidden\"}");
                })
                .defaultAuthenticationEntryPointFor(
                    (request, response, authException) -> {

                        response.setStatus(
                            HttpStatus.UNAUTHORIZED.value()
                        );

                        response.setContentType("application/json");
                        response.setCharacterEncoding("UTF-8");

                        response.getWriter().write(
                            "{\"error\":\"UNAUTHORIZED\","
                            + "\"message\":\"Login required\"}"
                        );
                    },
                    new AntPathRequestMatcher("/api/**")
                )
            )

            // Normal web sayfaları için Login ekranı
            .formLogin(form -> form
                .loginPage("/login")
                .defaultSuccessUrl("/", true)
                .permitAll()
            )

            // JSON Logout API
            .logout(logout -> logout
                .logoutUrl("/api/auth/logout")
                .logoutSuccessHandler(
                    (request, response, authentication) -> {
                        response.setStatus(
                            HttpServletResponse.SC_NO_CONTENT
                        );
                    }
                )
                .permitAll()
            );

        return http.build();
    }
}