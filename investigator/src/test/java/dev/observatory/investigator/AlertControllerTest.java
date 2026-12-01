package dev.observatory.investigator;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class AlertControllerTest {
    @SuppressWarnings("unchecked")
    private final ObjectProvider<EpisodePolicy> policies = mock(ObjectProvider.class);
    private final EpisodePolicy policy = mock(EpisodePolicy.class);
    private final SimpleMeterRegistry registry = new SimpleMeterRegistry();
    private final MockMvc mvc = MockMvcBuilders
            .standaloneSetup(new AlertController(policies, new InvestigatorMetrics(registry)))
            .setControllerAdvice(new ApiErrors()).build();

    @Test
    void mixedGroupUsesTheStatusOfEachAlert() throws Exception {
        when(policies.getIfAvailable()).thenReturn(policy);
        mvc.perform(post("/api/v1/webhooks/alerts").contentType(MediaType.APPLICATION_JSON).content(payload()))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.accepted").value(2))
                .andExpect(jsonPath("$.skipped").value(0));
        verify(policy).handle(argThat(AlertEvent::resolved));
        verify(policy).handle(argThat(event -> event != null && !event.resolved()));
        verifyNoMoreInteractions(policy);
    }

    @Test
    void unsupportedAlertIsSkippedWithoutDroppingTheValidOnesInTheSameBatch() throws Exception {
        when(policies.getIfAvailable()).thenReturn(policy);
        mvc.perform(post("/api/v1/webhooks/alerts").contentType(MediaType.APPLICATION_JSON)
                        .content(payload().replace("payment-service", "unknown-service")))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.accepted").value(1))
                .andExpect(jsonPath("$.skipped").value(1));
        verify(policy).handle(argThat(event -> event != null && event.service().equals("demo-crash")));
        verifyNoMoreInteractions(policy);
        assertThat(registry.get("investigator.alerts").tag("outcome", "rejected").counter().count()).isEqualTo(1);
        assertThat(registry.get("investigator.alerts").tag("outcome", "accepted").counter().count()).isEqualTo(1);
    }

    @Test
    void batchWithNoSupportedAlertIsRejected() throws Exception {
        when(policies.getIfAvailable()).thenReturn(policy);
        mvc.perform(post("/api/v1/webhooks/alerts").contentType(MediaType.APPLICATION_JSON)
                        .content(payload().replace("\"critical\"", "\"page-me\"")))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(policy);
    }

    @Test
    void malformedJsonShapeIsRejectedBeforeAnyAlertIsHandled() throws Exception {
        when(policies.getIfAvailable()).thenReturn(policy);
        mvc.perform(post("/api/v1/webhooks/alerts").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"alerts\":[]}"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(policy);
    }

    private String payload() throws IOException {
        try (var file = getClass().getResourceAsStream("/fixtures/mixed-alerts.json")) {
            return new String(file.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
