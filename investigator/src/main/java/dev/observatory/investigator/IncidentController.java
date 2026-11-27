package dev.observatory.investigator;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.context.annotation.Profile;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.json.JsonMapper;

@RestController
@Profile("!portfolio")
@RequestMapping("/api/v1/incidents")
class IncidentController {
    private final IncidentRepository incidents;
    private final InvestigationRepository investigations;
    private final InvestigationQueue queue;
    private final JsonMapper json;

    IncidentController(IncidentRepository incidents, InvestigationRepository investigations,
                       InvestigationQueue queue, JsonMapper json) {
        this.incidents = incidents;
        this.investigations = investigations;
        this.queue = queue;
        this.json = json;
    }

    @GetMapping
    PageView<Incident.View> history(@RequestParam(required = false) AlertEvent.Status status,
                                    @RequestParam(required = false) AlertEvent.Severity severity,
                                    @RequestParam(defaultValue = "0") @Min(0) @Max(10000) int page,
                                    @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return PageView.of(incidents.search(status, severity, newest(page, size)).map(Incident::view));
    }

    @GetMapping("/{id}")
    Incident.View detail(@PathVariable UUID id) {
        return requireIncident(id).view();
    }

    @GetMapping("/{id}/investigations")
    PageView<Investigation.View> reports(@PathVariable UUID id,
                                        @RequestParam(defaultValue = "0") @Min(0) @Max(10000) int page,
                                        @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        requireIncident(id);
        return PageView.of(investigations.findByIncidentId(id, newest(page, size))
                .map(row -> new Investigation.View(row.id, row.incidentId, row.status, row.modelName,
                        row.report == null ? null : json.readTree(row.report), row.failureReason, row.createdAt, row.completedAt)));
    }

    @PostMapping("/{id}/investigate")
    @ResponseStatus(HttpStatus.ACCEPTED)
    @Transactional
    public Queued investigate(@PathVariable UUID id) {
        return new Queued(queue.enqueueForExistingIncident(id));
    }

    @GetMapping("/summary")
    Summary summary() {
        var statuses = new EnumMap<AlertEvent.Status, Long>(AlertEvent.Status.class);
        var severities = new EnumMap<AlertEvent.Severity, Long>(AlertEvent.Severity.class);
        for (var value : AlertEvent.Status.values()) statuses.put(value, 0L);
        for (var value : AlertEvent.Severity.values()) severities.put(value, 0L);
        long total = 0;
        for (Object[] row : incidents.counts()) {
            long count = (long) row[2];
            statuses.merge((AlertEvent.Status) row[0], count, Long::sum);
            severities.merge((AlertEvent.Severity) row[1], count, Long::sum);
            total += count;
        }
        return new Summary(total, statuses, severities);
    }

    private Incident requireIncident(UUID id) {
        return incidents.findById(id).orElseThrow(IncidentController::notFound);
    }

    static ResponseStatusException notFound() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "Incident not found");
    }

    private static PageRequest newest(int page, int size) {
        return PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, "createdAt", "id"));
    }

    record PageView<T>(List<T> items, int page, int size, long total) {
        static <T> PageView<T> of(Page<T> page) {
            return new PageView<>(page.getContent(), page.getNumber(), page.getSize(), page.getTotalElements());
        }
    }
    record Summary(long total, Map<AlertEvent.Status, Long> byStatus, Map<AlertEvent.Severity, Long> bySeverity) {}
    record Queued(UUID investigationId) {}
}
