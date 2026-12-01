package dev.observatory.investigator;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ActiveProfiles;

import static org.assertj.core.api.Assertions.assertThat;

@ActiveProfiles("portfolio")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class PortfolioPreviewTest {
    @LocalServerPort int port;

    @Test
    void servesReadOnlyPreviewWithoutADatabase() throws Exception {
        try (HttpClient client = HttpClient.newHttpClient()) {
            var index = get(client, "/");
            assertThat(index.statusCode()).isEqualTo(200);
            assertThat(index.body()).contains("Incident Observatory");
            var feed = get(client, "/incidents.json");
            assertThat(feed.statusCode()).isEqualTo(200);
            assertThat(feed.body().trim()).startsWith("[");
            assertThat(get(client, "/api/v1/incidents").statusCode()).isEqualTo(404);
            assertThat(get(client, "/actuator/health").statusCode()).isEqualTo(200);
            assertThat(get(client, "/actuator/prometheus").statusCode()).isEqualTo(404);
            var post = HttpRequest.newBuilder(uri("/api/v1/webhooks/alerts"))
                    .POST(HttpRequest.BodyPublishers.ofString("{}")).build();
            assertThat(client.send(post, HttpResponse.BodyHandlers.ofString()).statusCode()).isEqualTo(404);
        }
    }

    private HttpResponse<String> get(HttpClient client, String path) throws Exception {
        return client.send(HttpRequest.newBuilder(uri(path)).GET().build(), HttpResponse.BodyHandlers.ofString());
    }

    private URI uri(String path) {
        return URI.create("http://127.0.0.1:" + port + path);
    }
}
