package dev.observatory.investigator;

import java.time.Duration;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/** Names every metric the investigator publishes about itself, so dashboards and alert rules have one source. */
@Component
@Profile("!portfolio")
class InvestigatorMetrics {
    private final MeterRegistry registry;

    InvestigatorMetrics(MeterRegistry registry) {
        this.registry = registry;
        // Publish counters at zero so Prometheus increase() also counts the first event.
        counter("accepted");
        counter("rejected");
        Counter.builder("investigator.lease.lost").register(registry);
    }

    void registerProvider(String provider) {
        for (Investigation.Status status : new Investigation.Status[] {Investigation.Status.COMPLETED,
                Investigation.Status.INSUFFICIENT_EVIDENCE, Investigation.Status.FAILED}) {
            outcomes(status, provider);
        }
    }

    private Counter outcomes(Investigation.Status status, String provider) {
        return Counter.builder("investigator.investigations")
                .description("Investigations that reached a final state")
                .tag("status", status.name()).tag("provider", provider)
                .register(registry);
    }

    void alertsReceived(int accepted, int rejected) {
        counter("accepted").increment(accepted);
        counter("rejected").increment(rejected);
    }

    void investigationFinished(Investigation.Status status, String provider, Duration processing,
                               Duration alertToReport) {
        outcomes(status, provider).increment();
        Timer.builder("investigator.investigation.duration")
                .description("Time from claiming a job to saving its result")
                .tag("status", status.name()).publishPercentileHistogram()
                .register(registry).record(processing);
        if (alertToReport != null && status != Investigation.Status.FAILED && !alertToReport.isNegative()) {
            Timer.builder("investigator.alert.to.report")
                    .description("Time from the alert firing to the first saved report for the incident")
                    .publishPercentileHistogram()
                    .minimumExpectedValue(Duration.ofSeconds(1)).maximumExpectedValue(Duration.ofMinutes(10))
                    .register(registry).record(alertToReport);
        }
    }

    void leaseLost() {
        Counter.builder("investigator.lease.lost")
                .description("Results discarded because the worker's lease had expired")
                .register(registry).increment();
    }

    private Counter counter(String outcome) {
        return Counter.builder("investigator.alerts")
                .description("Alert notifications received on the webhook")
                .tag("outcome", outcome).register(registry);
    }
}
