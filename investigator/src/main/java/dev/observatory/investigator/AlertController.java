package dev.observatory.investigator;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@Profile("!portfolio")
@RequestMapping("/api/v1/webhooks/alerts")
class AlertController {
    private final ObjectProvider<EpisodePolicy> policies;

    AlertController(ObjectProvider<EpisodePolicy> policies) {
        this.policies = policies;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.ACCEPTED)
    @Transactional
    public void accept(@Valid @RequestBody Webhook webhook) {
        List<AlertEvent> events = webhook.alerts().stream().map(AlertController::convert).toList();
        EpisodePolicy policy = policies.getIfAvailable();
        if (policy == null) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Alert episode handler is not installed");
        }
        events.forEach(policy::handle);
    }

    private static AlertEvent convert(Notification item) {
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
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid alert episode, labels, or status");
        }
        return new AlertEvent(item.fingerprint(), name, service, pod,
                "critical".equals(severity) ? AlertEvent.Severity.CRITICAL : AlertEvent.Severity.WARNING,
                item.startsAt(), resolved ? item.endsAt() : null, resolved);
    }

    record Webhook(@NotEmpty @Size(max = 100) List<@NotNull @Valid Notification> alerts) {}
    record Notification(@NotNull String status, @NotNull String fingerprint, @NotNull Instant startsAt,
                        Instant endsAt, @NotNull Map<String, @NotNull String> labels) {}
}
