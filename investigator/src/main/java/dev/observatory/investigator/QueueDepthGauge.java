package dev.observatory.investigator;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** Reports queued and processing investigations at scrape time, using the partial index on pending jobs. */
@Component
@Profile("!portfolio")
class QueueDepthGauge {
    QueueDepthGauge(JdbcClient jdbc, MeterRegistry registry) {
        for (String state : new String[] {"QUEUED", "PROCESSING"}) {
            Gauge.builder("investigator.queue.depth", () -> jdbc
                            .sql("SELECT count(*) FROM investigation WHERE status = :status")
                            .param("status", state).query(Long.class).single())
                    .description("Investigations waiting for or held by a worker")
                    .tag("state", state.toLowerCase())
                    .register(registry);
        }
    }
}
