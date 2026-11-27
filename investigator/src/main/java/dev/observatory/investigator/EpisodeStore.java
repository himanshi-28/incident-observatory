package dev.observatory.investigator;

import java.sql.Types;
import java.util.Optional;
import java.util.UUID;

import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
@Profile("!portfolio")
class EpisodeStore {
    private final JdbcClient jdbc;
    private final InvestigationQueue queue;

    EpisodeStore(JdbcClient jdbc, InvestigationQueue queue) {
        this.jdbc = jdbc;
        this.queue = queue;
    }

    Optional<UUID> insertEpisode(AlertEvent event) {
        return jdbc.sql("""
                INSERT INTO incident (id, fingerprint, alert_name, service_name, pod, severity, status, started_at, resolved_at)
                VALUES (:id, :fingerprint, :name, :service, :pod, :severity, :status, :start, :end)
                ON CONFLICT (fingerprint, started_at) DO NOTHING
                RETURNING id
                """)
                .param("id", UUID.randomUUID()).param("fingerprint", event.fingerprint())
                .param("name", event.name()).param("service", event.service())
                .param("pod", event.pod(), Types.VARCHAR).param("severity", event.severity().name())
                .param("status", event.resolved() ? "RESOLVED" : "OPEN")
                .param("start", event.start().atOffset(java.time.ZoneOffset.UTC))
                .param("end", event.end() == null ? null : event.end().atOffset(java.time.ZoneOffset.UTC),
                        Types.TIMESTAMP_WITH_TIMEZONE)
                .query(UUID.class).optional();
    }

    void closeMatchingEpisode(AlertEvent event) {
        jdbc.sql("""
                UPDATE incident SET status = 'RESOLVED', resolved_at = :end, updated_at = now()
                WHERE fingerprint = :fingerprint AND started_at = :start AND status = 'OPEN'
                """)
                .param("fingerprint", event.fingerprint())
                .param("start", event.start().atOffset(java.time.ZoneOffset.UTC))
                .param("end", event.end().atOffset(java.time.ZoneOffset.UTC))
                .update();
    }

    void enqueueFirstInvestigation(UUID incidentId) {
        queue.enqueue(incidentId);
    }
}
