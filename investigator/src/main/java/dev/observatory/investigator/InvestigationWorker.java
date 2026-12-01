package dev.observatory.investigator;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

@Component
@Profile("!portfolio")
class InvestigationWorker {
    private static final Logger log = LoggerFactory.getLogger(InvestigationWorker.class);
    private final InvestigationQueue queue;
    private final IncidentRepository incidents;
    private final TelemetryClient telemetry;
    private final AnalysisProvider provider;
    private final EvidenceReferencePolicy references;
    private final JsonMapper json;
    private final InvestigatorMetrics metrics;
    private final Clock clock;

    @Autowired
    InvestigationWorker(InvestigationQueue queue, IncidentRepository incidents, TelemetryClient telemetry,
                        AnalysisProvider provider, EvidenceReferencePolicy references, JsonMapper json,
                        InvestigatorMetrics metrics) {
        this(queue, incidents, telemetry, provider, references, json, metrics, Clock.systemUTC());
    }

    InvestigationWorker(InvestigationQueue queue, IncidentRepository incidents, TelemetryClient telemetry,
                        AnalysisProvider provider, EvidenceReferencePolicy references, JsonMapper json,
                        InvestigatorMetrics metrics, Clock clock) {
        this.queue = queue;
        this.incidents = incidents;
        this.telemetry = telemetry;
        this.provider = provider;
        this.references = references;
        this.json = json;
        this.metrics = metrics;
        this.clock = clock;
        metrics.registerProvider(provider.modelName());
    }

    @Scheduled(fixedDelayString = "${investigator.poll-ms:3000}")
    void poll() {
        queue.claim().ifPresent(this::investigate);
    }

    private void investigate(InvestigationQueue.Job job) {
        Instant claimedAt = clock.instant();
        Incident incident = null;
        try {
            incident = incidents.findById(job.incidentId()).orElseThrow();
            TelemetryClient.Result telemetryResult = telemetry.collect(incident, claimedAt);
            List<Evidence.Item> evidence = Evidence.prepare(telemetryResult.samples(), json);
            AnalysisReport report = evidence.isEmpty() ? AnalysisReport.insufficient() : provider.analyze(incident, evidence);
            var observedServices = new HashSet<String>();
            observedServices.add(incident.serviceName);
            evidence.forEach(item -> observedServices.add(item.service()));
            report.validateShape(observedServices);
            references.validate(report, evidence);
            var citedIds = report.supportingEvidenceIds();
            var reportEvidence = evidence.stream().filter(item -> citedIds.contains(item.id())).toList();
            var saved = new SavedReport(report.sanitized(), reportEvidence, telemetryResult.unavailable());
            var status = report.insufficientEvidence()
                    ? Investigation.Status.INSUFFICIENT_EVIDENCE : Investigation.Status.COMPLETED;
            complete(job, incident, claimedAt, status, json.writeValueAsString(saved), null);
        } catch (AnalysisProvider.Failure e) {
            complete(job, incident, claimedAt, Investigation.Status.FAILED, null, e.getMessage());
        } catch (IllegalArgumentException e) {
            complete(job, incident, claimedAt, Investigation.Status.FAILED, null, "Investigation report failed validation");
        } catch (RuntimeException e) {
            log.warn("Unexpected investigation failure for {} ({})", job.id(), e.getClass().getSimpleName());
            complete(job, incident, claimedAt, Investigation.Status.FAILED, null, "Investigation could not be completed");
        }
    }

    private void complete(InvestigationQueue.Job job, Incident incident, Instant claimedAt,
                          Investigation.Status status, String report, String reason) {
        if (!queue.finish(job, status, provider.modelName(), report, reason)) {
            log.warn("Investigation {} lost its lease before saving {}", job.id(), status);
            metrics.leaseLost();
            return;
        }
        Instant now = clock.instant();
        Duration alertToReport = !job.firstAttempt() || incident == null || incident.startedAt == null
                ? null : Duration.between(incident.startedAt, now);
        metrics.investigationFinished(status, provider.modelName(), Duration.between(claimedAt, now), alertToReport);
        log.info("Investigation {} finished as {} in {} ms", job.id(), status,
                Duration.between(claimedAt, now).toMillis());
    }

    record SavedReport(AnalysisReport analysis, List<Evidence.Item> citedEvidence, List<String> unavailableSources) {}
}
