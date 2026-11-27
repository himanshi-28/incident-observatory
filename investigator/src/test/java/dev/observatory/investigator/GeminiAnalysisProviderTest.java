package dev.observatory.investigator;

import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

class GeminiAnalysisProviderTest {
    private final RestClient.Builder client = RestClient.builder();
    private final MockRestServiceServer server = MockRestServiceServer.bindTo(client).build();
    private final GeminiAnalysisProvider provider = new GeminiAnalysisProvider(client.build(), new JsonMapper(), "test", "test-only");

    @Test
    void retriesTransientFailureOnceAndStopsOnRateLimit() {
        server.expect(requestTo("/v1beta/models/test:generateContent"))
                .andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE).header("Retry-After", "0"));
        server.expect(requestTo("/v1beta/models/test:generateContent"))
                .andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS).header("Retry-After", "120"));

        assertThatThrownBy(() -> provider.analyze(incident(), List.of()))
                .isInstanceOf(AnalysisProvider.Failure.class).hasMessage("Gemini rate limit reached");
        server.verify();
    }

    @Test
    void rejectsFieldsWithWrongJsonTypes() {
        server.expect(requestTo("/v1beta/models/test:generateContent"))
                .andRespond(withSuccess("""
                        {"candidates":[{"finishReason":"STOP","content":{"parts":[{"text":"{\\"insufficientEvidence\\":\\"yes\\"}"}]}}]}
                        """, MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> provider.analyze(incident(), List.of()))
                .isInstanceOf(AnalysisProvider.Failure.class).hasMessageContaining("schema");
        server.verify();
    }

    static Incident incident() {
        var incident = new Incident();
        incident.alertName = "HighHttp5xx";
        incident.serviceName = "payment-service";
        incident.startedAt = Instant.parse("2026-08-15T15:03:00Z");
        return incident;
    }
}
