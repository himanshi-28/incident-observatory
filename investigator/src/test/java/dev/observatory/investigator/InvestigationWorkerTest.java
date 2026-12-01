package dev.observatory.investigator;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class InvestigationWorkerTest {
    private static final Instant ALERT_START = Instant.parse("2026-08-15T15:03:00Z");
    private static final Instant NOW = ALERT_START.plusSeconds(42);

    private final InvestigationQueue queue = mock(InvestigationQueue.class);
    private final IncidentRepository incidents = mock(IncidentRepository.class);
    private final TelemetryClient telemetry = mock(TelemetryClient.class);
    private final AnalysisProvider provider = mock(AnalysisProvider.class);
    private final SimpleMeterRegistry registry = new SimpleMeterRegistry();
    private final JsonMapper json = new JsonMapper();
    private final InvestigationQueue.Job job = new InvestigationQueue.Job(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), true);
    private final Incident incident = GeminiAnalysisProviderTest.incident();

    private InvestigationWorker worker;

    @BeforeEach
    void setUp() {
        when(provider.modelName()).thenReturn("test-model");
        worker = new InvestigationWorker(queue, incidents, telemetry, provider, new DefaultEvidenceReferencePolicy(),
                json, new InvestigatorMetrics(registry), Clock.fixed(NOW, ZoneOffset.UTC));
        incident.id = job.incidentId();
        when(queue.claim()).thenReturn(Optional.of(job));
        when(incidents.findById(job.incidentId())).thenReturn(Optional.of(incident));
        when(queue.finish(any(), any(), any(), any(), any())).thenReturn(true);
    }

    @Test
    void savesACompletedReportWithOnlyTheCitedEvidenceAndRecordsAlertToReportTime() {
        givenTelemetry(paymentError(), healthyLog());
        when(provider.analyze(eq(incident), anyList())).thenAnswer(call -> {
            List<Evidence.Item> items = call.getArgument(1);
            var error = items.stream().filter(item -> item.kind() == Evidence.Kind.ERROR).findFirst().orElseThrow();
            return report(List.of(error.id()), List.of("payment-service"));
        });

        worker.poll();

        var saved = captureFinish(Investigation.Status.COMPLETED);
        assertThat(saved).contains("processor returned an internal failure").doesNotContain("Payment accepted");
        assertThat(registry.get("investigator.investigations").tag("status", "COMPLETED").counter().count()).isEqualTo(1);
        var alertToReport = registry.get("investigator.alert.to.report").timer();
        assertThat(alertToReport.count()).isEqualTo(1);
        assertThat(alertToReport.totalTime(java.util.concurrent.TimeUnit.SECONDS)).isEqualTo(42);
    }

    @Test
    void manualReRunIsLeftOutOfAlertToReportTiming() {
        var rerun = new InvestigationQueue.Job(UUID.randomUUID(), job.incidentId(), UUID.randomUUID(), false);
        when(queue.claim()).thenReturn(Optional.of(rerun));
        givenTelemetry();

        worker.poll();

        assertThat(registry.get("investigator.investigations").tag("status", "INSUFFICIENT_EVIDENCE").counter().count())
                .isEqualTo(1);
        assertThat(registry.find("investigator.alert.to.report").timer()).isNull();
    }

    @Test
    void missingEvidenceIsInsufficientWithoutCallingTheProvider() {
        givenTelemetry();

        worker.poll();

        assertThat(captureFinish(Investigation.Status.INSUFFICIENT_EVIDENCE)).contains("\"insufficientEvidence\":true");
        verify(provider, never()).analyze(any(), any());
    }

    @Test
    void hallucinatedCitationFailsValidationAndNothingIsSaved() {
        givenTelemetry(paymentError());
        when(provider.analyze(any(), anyList())).thenReturn(report(List.of("E99"), List.of("payment-service")));

        worker.poll();

        verify(queue).finish(job, Investigation.Status.FAILED, "test-model", null, "Investigation report failed validation");
        assertThat(registry.find("investigator.alert.to.report").timer()).isNull();
    }

    @Test
    void serviceTheEvidenceNeverMentionedFailsValidation() {
        givenTelemetry(paymentError());
        when(provider.analyze(any(), anyList())).thenReturn(report(List.of("E1"), List.of("inventory-service")));

        worker.poll();

        verify(queue).finish(job, Investigation.Status.FAILED, "test-model", null, "Investigation report failed validation");
    }

    @Test
    void providerOutageIsRecordedAsAFailedAttempt() {
        givenTelemetry(paymentError());
        when(provider.analyze(any(), anyList())).thenThrow(new AnalysisProvider.Failure("Gemini rate limit reached"));

        worker.poll();

        verify(queue).finish(job, Investigation.Status.FAILED, "test-model", null, "Gemini rate limit reached");
        assertThat(registry.get("investigator.investigations").tag("status", "FAILED").counter().count()).isEqualTo(1);
    }

    @Test
    void lostLeaseIsCountedAndNotReportedAsFinished() {
        givenTelemetry();
        when(queue.finish(any(), any(), any(), any(), any())).thenReturn(false);

        worker.poll();

        assertThat(registry.get("investigator.lease.lost").counter().count()).isEqualTo(1);
        assertThat(registry.find("investigator.investigations").counters())
                .hasSize(3).allSatisfy(counter -> assertThat(counter.count()).isZero());
    }

    @Test
    void doesNothingWhenTheQueueIsEmpty() {
        when(queue.claim()).thenReturn(Optional.empty());

        worker.poll();

        verifyNoInteractions(telemetry);
        verify(provider, never()).analyze(any(), any());
        verify(queue, never()).finish(any(), any(), any(), any(), any());
    }

    private void givenTelemetry(Evidence.Sample... samples) {
        when(telemetry.collect(eq(incident), any())).thenReturn(new TelemetryClient.Result(List.of(samples), List.of()));
    }

    private String captureFinish(Investigation.Status status) {
        var report = ArgumentCaptor.forClass(String.class);
        verify(queue).finish(eq(job), eq(status), eq("test-model"), report.capture(), isNull());
        return report.getValue();
    }

    private static Evidence.Sample paymentError() {
        return new Evidence.Sample(Evidence.Kind.ERROR, "payment-service", ALERT_START.plusSeconds(5),
                "Demo payment processor returned an internal failure", null, null);
    }

    private static Evidence.Sample healthyLog() {
        return new Evidence.Sample(Evidence.Kind.WARN, "payment-service", ALERT_START.plusSeconds(6),
                "Payment accepted after retry", null, null);
    }

    private static AnalysisReport report(List<String> citations, List<String> services) {
        return new AnalysisReport(false, "Payment errors", "The payment processor failed.", citations, services,
                List.of("Check the processor."), List.of());
    }
}
