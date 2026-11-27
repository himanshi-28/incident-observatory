package dev.observatory.order;

import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1/orders")
class OrderController {
    private static final Logger log = LoggerFactory.getLogger(OrderController.class);
    private final Map<UUID, Order> orders = new ConcurrentHashMap<>();
    private final RestClient payment;
    private final boolean demoEnabled;

    OrderController(@Value("${payment.url}") String paymentUrl,
                    @Value("${demo.enabled}") boolean demoEnabled) {
        var http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(1)).build();
        var factory = new JdkClientHttpRequestFactory(http);
        factory.setReadTimeout(Duration.ofSeconds(3));
        this.payment = RestClient.builder().baseUrl(paymentUrl).requestFactory(factory).build();
        this.demoEnabled = demoEnabled;
    }

    @PostMapping
    ResponseEntity<Order> create(@Valid @RequestBody OrderRequest request,
                                 @RequestHeader(name = "X-Demo-Fault", required = false) String fault) {
        UUID orderId = UUID.randomUUID();
        String requestId = UUID.randomUUID().toString();
        try (var context = MDC.putCloseable("request_id", requestId)) {
            payment.post().uri("/api/v1/payments")
                    .header("X-Request-Id", requestId)
                    .headers(headers -> {
                        if (demoEnabled && ("error".equals(fault) || "slow".equals(fault))) {
                            headers.set("X-Demo-Fault", fault);
                        }
                    })
                    .body(new PaymentRequest(orderId, request.amountCents()))
                    .retrieve().toBodilessEntity();

            var order = new Order(orderId, request.amountCents(), "PAID");
            orders.put(orderId, order);
            log.info("Order paid");
            return ResponseEntity.created(URI.create("/api/v1/orders/" + orderId)).body(order);
        } catch (RestClientResponseException e) {
            try (var context = MDC.putCloseable("request_id", requestId)) {
                log.error("Payment returned HTTP {}", e.getStatusCode().value());
            }
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Payment failed");
        } catch (ResourceAccessException e) {
            try (var context = MDC.putCloseable("request_id", requestId)) {
                log.error("Payment unavailable within the request deadline");
            }
            throw new ResponseStatusException(HttpStatus.GATEWAY_TIMEOUT, "Payment unavailable");
        }
    }

    @GetMapping("/{id}")
    Order read(@PathVariable UUID id) {
        Order order = orders.get(id);
        if (order == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Order not found");
        }
        return order;
    }

    record OrderRequest(@Min(1) @Max(1_000_000) long amountCents) {}
    record PaymentRequest(UUID orderId, long amountCents) {}
    record Order(UUID id, long amountCents, String status) {}
}
