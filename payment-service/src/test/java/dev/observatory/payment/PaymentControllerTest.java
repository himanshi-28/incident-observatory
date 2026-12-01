package dev.observatory.payment;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class PaymentControllerTest {
    private static final String BODY = "{\"orderId\":\"2a4b45db-9dd8-42d8-b939-f54f23d89f48\",\"amountCents\":500}";

    private MockMvc mvc(boolean demoEnabled) {
        return MockMvcBuilders.standaloneSetup(new PaymentController(demoEnabled)).build();
    }

    @Test
    void acceptsAValidPayment() throws Exception {
        mvc(false).perform(post("/api/v1/payments").contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ACCEPTED"))
                .andExpect(jsonPath("$.orderId").value("2a4b45db-9dd8-42d8-b939-f54f23d89f48"));
    }

    @Test
    void rejectsAnAmountOutsideTheAllowedRange() throws Exception {
        mvc(false).perform(post("/api/v1/payments").contentType(MediaType.APPLICATION_JSON)
                        .content(BODY.replace("500", "0")))
                .andExpect(status().isBadRequest());
    }

    @Test
    void injectsAServerErrorOnlyWhenDemoFaultsAreEnabled() throws Exception {
        mvc(true).perform(post("/api/v1/payments").contentType(MediaType.APPLICATION_JSON).content(BODY)
                        .header("X-Demo-Fault", "error"))
                .andExpect(status().isInternalServerError());
        mvc(false).perform(post("/api/v1/payments").contentType(MediaType.APPLICATION_JSON).content(BODY)
                        .header("X-Demo-Fault", "error"))
                .andExpect(status().isOk());
    }

    @Test
    void malformedRequestIdDoesNotBreakTheRequest() throws Exception {
        mvc(false).perform(post("/api/v1/payments").contentType(MediaType.APPLICATION_JSON).content(BODY)
                        .header("X-Request-Id", "not-a-uuid\nforged-log-line"))
                .andExpect(status().isOk());
    }
}
