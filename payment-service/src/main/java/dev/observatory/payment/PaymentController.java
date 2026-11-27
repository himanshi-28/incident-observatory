package dev.observatory.payment;

import java.util.UUID;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1/payments")
class PaymentController {
    private static final Logger log = LoggerFactory.getLogger(PaymentController.class);
    private final boolean demoEnabled;

    PaymentController(@Value("${demo.enabled}") boolean demoEnabled) {
        this.demoEnabled = demoEnabled;
    }

    @PostMapping
    Payment process(@Valid @RequestBody PaymentRequest request,
                    @RequestHeader(name = "X-Request-Id", required = false) String suppliedId,
                    @RequestHeader(name = "X-Demo-Fault", required = false) String fault) {
        String requestId = safeRequestId(suppliedId);
        try (var context = MDC.putCloseable("request_id", requestId)) {
            if (demoEnabled && "error".equals(fault)) {
                log.error("Demo payment processor returned an internal failure");
                throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "Demo payment failed");
            }
            if (demoEnabled && "slow".equals(fault)) {
                log.warn("Demo payment processor is delaying responses");
                delay();
            }
            log.info("Payment accepted");
            return new Payment(UUID.randomUUID(), request.orderId(), "ACCEPTED");
        }
    }

    private static void delay() {
        try {
            Thread.sleep(1200);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Payment interrupted");
        }
    }

    private static String safeRequestId(String value) {
        if (value != null && value.length() == 36) {
            try {
                return UUID.fromString(value).toString();
            } catch (IllegalArgumentException ignored) {
                // Replace malformed IDs before adding them to telemetry.
            }
        }
        return UUID.randomUUID().toString();
    }

    record PaymentRequest(@NotNull UUID orderId, @Min(1) @Max(1_000_000) long amountCents) {}
    record Payment(UUID id, UUID orderId, String status) {}
}
