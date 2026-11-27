package dev.observatory.investigator;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class AlertControllerTest {
    @SuppressWarnings("unchecked")
    private final ObjectProvider<EpisodePolicy> policies = mock(ObjectProvider.class);
    private final EpisodePolicy policy = mock(EpisodePolicy.class);
    private final org.springframework.test.web.servlet.MockMvc mvc =
            MockMvcBuilders.standaloneSetup(new AlertController(policies)).setControllerAdvice(new ApiErrors()).build();

    @Test
    void mixedGroupUsesTheStatusOfEachAlert() throws Exception {
        when(policies.getIfAvailable()).thenReturn(policy);
        mvc.perform(post("/api/v1/webhooks/alerts").contentType(MediaType.APPLICATION_JSON).content(payload()))
                .andExpect(status().isAccepted());
        verify(policy).handle(argThat(AlertEvent::resolved));
        verify(policy).handle(argThat(event -> event != null && !event.resolved()));
        verifyNoMoreInteractions(policy);
    }

    @Test
    void validatesWholeBatchBeforeCallingEpisodePolicy() throws Exception {
        when(policies.getIfAvailable()).thenReturn(policy);
        mvc.perform(post("/api/v1/webhooks/alerts").contentType(MediaType.APPLICATION_JSON)
                        .content(payload().replace("payment-service", "unknown-service")))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(policy);
    }

    private String payload() throws IOException {
        try (var file = getClass().getResourceAsStream("/fixtures/mixed-alerts.json")) {
            return new String(file.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
