package com.mediary.common;

import com.mediary.testsupport.MediaryDatabaseTest;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@MediaryDatabaseTest
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"server.address=127.0.0.1", "spring.sql.init.mode=never"})
class GuestCatalogHttpIntegrationTest {
    @LocalServerPort
    int port;

    @Test
    void firstGuestRequestRendersTheEntireCatalogAndItsCsrfToken() throws Exception {
        // A real servlet response can commit its headers while Thymeleaf is still rendering.
        var guest = HttpClient.newHttpClient();
        var home = get(guest, "/");

        assertEquals(200, home.statusCode());
        assertTrue(home.body().stripTrailing().endsWith("</html>"));
        assertTrue(home.body().contains("Create account"));
        assertTrue(Pattern.compile("const csrfToken\\s*=\\s*\"[^\"]+\"").matcher(home.body()).find());
        assertTrue(home.headers().allValues("Set-Cookie").stream()
                .anyMatch(cookie -> cookie.startsWith("JSESSIONID=")));

        var results = get(guest, "/api/media?q=Inception");
        assertEquals(200, results.statusCode());
        assertTrue(results.body().contains("Inception"));

        var detail = get(guest, "/api/media/1");
        assertEquals(200, detail.statusCode());
        assertTrue(detail.body().contains("Christopher Nolan"));
    }

    private HttpResponse<String> get(HttpClient client, String path) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                .timeout(Duration.ofSeconds(10))
                .build();
        return client.send(request, HttpResponse.BodyHandlers.ofString());
    }
}
