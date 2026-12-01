package dev.observatory.investigator;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

/**
 * Receives Alertmanager notifications. Each alert in a batch is checked on its own: an unknown or malformed
 * alert is skipped and counted, and the valid alerts sent with it are still stored. Alertmanager does not
 * retry a 4xx response, so rejecting the whole batch would silently lose the valid alerts.
 */
@RestController
@Profile("!portfolio")
@RequestMapping("/api/v1/webhooks/alerts")
class AlertController {
    private static final Logger log = LoggerFactory.getLogger(AlertController.class);
    private final ObjectProvider<EpisodePolicy> policies;
    private final InvestigatorMetrics metrics;

    AlertController(ObjectProvider<EpisodePolicy> policies, InvestigatorMetrics metrics) {
        this.policies = policies;
        this.metrics = metrics;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.ACCEPTED)
    @Transactional
    public Receipt accept(@Valid @RequestBody Webhook webhook) {
        EpisodePolicy policy = policies.getIfAvailable();
        if (policy == null) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Alert episode handler is not installed");
        }
        List<AlertEvent> events = new ArrayList<>();
        int rejected = 0;
        for (Notification item : webhook.alerts()) {
            var event = convert(item);
            if (event.isPresent()) {
                events.add(event.get());
            } else {
                rejected++;
                log.warn("Skipped an alert with unsupported labels or status (alertname={})",
                        safeLabel(item.labels().get("alertname")));
            }
        }
        metrics.alertsReceived(events.size(), rejected);
        if (events.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "No alert in the batch has supported labels and status");
        }
        events.forEach(policy::handle);
        return new Receipt(events.size(), rejected);
    }

    static Optional<AlertEvent> convert(Notification item) {
        boolean resolved = "resolved".equals(item.status());
        String service = item.labels().getOrDefault("service_name", "");
        String name = item.labels().getOrDefault("alertname", "");
        String severity = item.labels().getOrDefault("severity", "");
        String pod = item.labels().get("pod");
        if ((!resolved && !"firing".equals(item.status()))
                || !item.fingerprint().matches("[a-f0-9]{16}")
                || !AlertEvent.SERVICES.contains(service) || !AlertEvent.ALERTS.contains(name)
                || !List.of("warning", "critical").contains(severity)
                || (pod != null && !pod.matches("[a-z0-9][a-z0-9.-]{0,252}"))
                || (resolved && (item.endsAt() == null || item.endsAt().isBefore(item.startsAt())))) {
            return Optional.empty();
        }
        return Optional.of(new AlertEvent(item.fingerprint(), name, service, pod,
                "critical".equals(severity) ? AlertEvent.Severity.CRITICAL : AlertEvent.Severity.WARNING,
                item.startsAt(), resolved ? item.endsAt() : null, resolved));
    }

    private static String safeLabel(String value) {
        return value != null && value.matches("[A-Za-z0-9_:]{1,60}") ? value : "<invalid>";
    }

    record Webhook(@NotEmpty @Size(max = 100) List<@NotNull @Valid Notification> alerts) {}
    record Notification(@NotNull String status, @NotNull String fingerprint, @NotNull Instant startsAt,
                        Instant endsAt, @NotNull Map<String, @NotNull String> labels) {}
    record Receipt(int accepted, int skipped) {}
}
