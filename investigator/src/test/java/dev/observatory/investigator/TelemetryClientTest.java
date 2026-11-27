package dev.observatory.investigator;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

class TelemetryClientTest {
    @Test
    void extractsCorrelatedErrorAndKeepsItWhenPrometheusIsUnavailable() throws IOException {
        Instant start = Instant.parse("2026-08-15T15:03:00Z");
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/v1/query_range", exchange -> reply(exchange, 503, "{}"));
        server.createContext("/loki/api/v1/query_range", exchange -> {
            String query = exchange.getRequestURI().getQuery();
            if (!query.contains("order-service|payment-service") || !query.contains("severity_text")) {
                reply(exchange, 400, "{}");
                return;
            }
            reply(exchange, 200, """
                    {"status":"success","data":{"result":[{"stream":{"service_name":"payment-service"},"values":[
                      ["%d","Payment failed",{"severity_text":"ERROR","trace_id":"aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
                       "request_id":"c4b6d7c8-aca0-4e99-84d2-a6da1d7aca14"}],
                      ["%d","Successful request",{"severity_text":"INFO"}]
                    ]}]}}
                    """.formatted(start.getEpochSecond() * 1_000_000_000L, start.getEpochSecond() * 1_000_000_000L));
        });
        server.start();
        try {
            String base = "http://127.0.0.1:" + server.getAddress().getPort();
            var settings = new InvestigatorSettings(base, base, "observatory", "mock", "mock", "",
                    Duration.ofMinutes(5), Duration.ofMinutes(2));
            var client = new TelemetryClient(settings, mock(KubernetesEvidence.class));
            var incident = GeminiAnalysisProviderTest.incident();
            incident.serviceName = "order-service";

            var result = client.collect(incident, start.plusSeconds(10));

            assertThat(result.unavailable()).containsExactly("Prometheus");
            assertThat(result.samples()).singleElement().satisfies(sample -> {
                assertThat(sample.kind()).isEqualTo(Evidence.Kind.ERROR);
                assertThat(sample.service()).isEqualTo("payment-service");
                assertThat(sample.traceId()).isEqualTo("aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa");
                assertThat(sample.requestId()).isEqualTo("c4b6d7c8-aca0-4e99-84d2-a6da1d7aca14");
            });
        } finally {
            server.stop(0);
        }
    }

    private static void reply(HttpExchange exchange, int status, String json) throws IOException {
        byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, bytes.length);
        try (var output = exchange.getResponseBody()) {
            output.write(bytes);
        }
    }
}
