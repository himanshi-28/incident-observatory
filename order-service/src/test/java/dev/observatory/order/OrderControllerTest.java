package dev.observatory.order;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Runs Order against a stub Payment server so the real HTTP client, timeouts and headers are exercised. */
class OrderControllerTest {
    private static final String BODY = "{\"amountCents\":500}";
    private final AtomicReference<Integer> paymentStatus = new AtomicReference<>(200);
    private final AtomicReference<Long> paymentDelayMs = new AtomicReference<>(0L);
    private final AtomicReference<String> lastRequestId = new AtomicReference<>();
    private final AtomicReference<String> lastFault = new AtomicReference<>();
    private HttpServer payment;
    private String paymentUrl;

    @BeforeEach
    void startPayment() throws IOException {
        payment = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        payment.createContext("/api/v1/payments", this::reply);
        payment.start();
        paymentUrl = "http://127.0.0.1:" + payment.getAddress().getPort();
    }

    @AfterEach
    void stopPayment() {
        payment.stop(0);
    }

    @Test
    void paidOrderIsCreatedAndCanBeReadBack() throws Exception {
        var mvc = mvc(false);
        var location = mvc.perform(post("/api/v1/orders").contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("PAID"))
                .andReturn().getResponse().getHeader("Location");

        mvc.perform(get(location)).andExpect(status().isOk()).andExpect(jsonPath("$.amountCents").value(500));
        assertThat(lastRequestId.get()).matches("[a-f0-9-]{36}");
    }

    @Test
    void paymentServerErrorBecomesBadGateway() throws Exception {
        paymentStatus.set(500);
        mvc(false).perform(post("/api/v1/orders").contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isBadGateway());
    }

    @Test
    void slowPaymentHitsTheReadTimeoutAndBecomesGatewayTimeout() throws Exception {
        paymentDelayMs.set(3_500L);
        mvc(false).perform(post("/api/v1/orders").contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isGatewayTimeout());
    }

    @Test
    void demoFaultIsForwardedOnlyWhenEnabledAndOnlyForKnownValues() throws Exception {
        mvc(false).perform(post("/api/v1/orders").contentType(MediaType.APPLICATION_JSON).content(BODY)
                .header("X-Demo-Fault", "error"));
        assertThat(lastFault.get()).isNull();

        mvc(true).perform(post("/api/v1/orders").contentType(MediaType.APPLICATION_JSON).content(BODY)
                .header("X-Demo-Fault", "drop-database"));
        assertThat(lastFault.get()).isNull();

        mvc(true).perform(post("/api/v1/orders").contentType(MediaType.APPLICATION_JSON).content(BODY)
                .header("X-Demo-Fault", "error"));
        assertThat(lastFault.get()).isEqualTo("error");
    }

    @Test
    void unknownOrderIsNotFound() throws Exception {
        mvc(false).perform(get("/api/v1/orders/2a4b45db-9dd8-42d8-b939-f54f23d89f48"))
                .andExpect(status().isNotFound());
    }

    private MockMvc mvc(boolean demoEnabled) {
        return MockMvcBuilders.standaloneSetup(new OrderController(paymentUrl, demoEnabled)).build();
    }

    private void reply(HttpExchange exchange) throws IOException {
        lastRequestId.set(exchange.getRequestHeaders().getFirst("X-Request-Id"));
        lastFault.set(exchange.getRequestHeaders().getFirst("X-Demo-Fault"));
        try {
            Thread.sleep(paymentDelayMs.get());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        byte[] body = "{\"status\":\"ACCEPTED\"}".getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        try {
            exchange.sendResponseHeaders(paymentStatus.get(), body.length);
            try (var output = exchange.getResponseBody()) {
                output.write(body);
            }
        } catch (IOException ignored) {
            // The client may already have timed out and closed the connection.
        }
    }
}
