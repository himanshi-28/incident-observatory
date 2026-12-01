package dev.observatory.investigator;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.Pageable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.annotation.Transactional;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(properties = {"investigator.poll-ms=60000"})
@Testcontainers(disabledWithoutDocker = true)
class PostgresStateTest {
    @Container
    static final PostgreSQLContainer DB = new PostgreSQLContainer("postgres:17.10-alpine")
            .withPassword(UUID.randomUUID().toString());

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry config) {
        config.add("spring.datasource.url", DB::getJdbcUrl);
        config.add("spring.datasource.username", DB::getUsername);
        config.add("spring.datasource.password", DB::getPassword);
    }

    @Autowired AlertController alerts;
    @Autowired EpisodeStore episodes;
    @Autowired IncidentRepository incidents;
    @Autowired InvestigationQueue queue;
    @Autowired InvestigationRepository investigations;
    @Autowired JdbcClient jdbc;

    @Test
    @Transactional
    void duplicateAndLateFiringKeepOneResolvedEpisode() {
        var fingerprint = "aa11111111111111";
        var start = Instant.parse("2026-08-15T15:05:00Z");
        var end = start.plusSeconds(20);

        deliver("firing", fingerprint, start, null);
        deliver("firing", fingerprint, start, null);
        deliver("resolved", fingerprint, start, end);
        deliver("firing", fingerprint, start, null);

        var ids = episodeIds(fingerprint);
        assertThat(ids).hasSize(1);
        var incident = incidents.findById(ids.getFirst()).orElseThrow();
        assertThat(incident.status).isEqualTo(AlertEvent.Status.RESOLVED);
        assertThat(incident.resolvedAt).isEqualTo(end);
        assertThat(investigations.findByIncidentId(incident.id, Pageable.unpaged()).getTotalElements()).isEqualTo(1);
    }

    @Test
    @Transactional
    void resolutionDeliveredFirstDoesNotCloseALaterEpisodeWithTheSameFingerprint() {
        var fingerprint = "bb11111111111111";
        var firstStart = Instant.parse("2026-08-15T15:06:00Z");
        var firstEnd = firstStart.plusSeconds(20);
        var secondStart = firstStart.plusSeconds(60);

        deliver("resolved", fingerprint, firstStart, firstEnd);
        var firstId = episodeIds(fingerprint).getFirst();
        assertThat(jdbc.sql("SELECT status FROM incident WHERE id = :id")
                .param("id", firstId).query(String.class).single()).isEqualTo("RESOLVED");

        deliver("firing", fingerprint, firstStart, null);
        deliver("firing", fingerprint, secondStart, null);
        deliver("resolved", fingerprint, firstStart, firstEnd);

        var ids = episodeIds(fingerprint);
        assertThat(ids).hasSize(2);
        assertThat(ids.getFirst()).isEqualTo(firstId);
        var first = incidents.findById(ids.getFirst()).orElseThrow();
        var second = incidents.findById(ids.getLast()).orElseThrow();
        assertThat(first.status).isEqualTo(AlertEvent.Status.RESOLVED);
        assertThat(first.resolvedAt).isEqualTo(firstEnd);
        assertThat(second.status).isEqualTo(AlertEvent.Status.OPEN);
        assertThat(second.resolvedAt).isNull();
        assertThat(investigations.findByIncidentId(first.id, Pageable.unpaged()).getTotalElements()).isEqualTo(1);
        assertThat(investigations.findByIncidentId(second.id, Pageable.unpaged()).getTotalElements()).isEqualTo(1);
    }

    @Test
    void concurrentInsertsCanCreateOnlyOneEpisodeAndLateFiringCannotReopenIt() throws Exception {
        var now = Instant.parse("2026-08-15T15:03:00Z");
        var event = new AlertEvent("e21a02ff6fba1251", "HighHttp5xx", "payment-service", null,
                AlertEvent.Severity.CRITICAL, now, null, false);
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var first = executor.submit(() -> episodes.insertEpisode(event));
            var second = executor.submit(() -> episodes.insertEpisode(event));
            var results = java.util.List.of(first.get(10, TimeUnit.SECONDS), second.get(10, TimeUnit.SECONDS));
            assertThat(results.stream().filter(java.util.Optional::isPresent)).hasSize(1);
        }
        var uid = jdbc.sql("SELECT id FROM incident WHERE fingerprint = 'e21a02ff6fba1251'")
                .query(UUID.class).single();
        episodes.closeMatchingEpisode(new AlertEvent(event.fingerprint(), event.name(), event.service(), null,
                event.severity(), now, now.plusSeconds(20), true));
        assertThat(episodes.insertEpisode(event)).isEmpty();
        assertThat(incidents.findById(uid).orElseThrow().status).isEqualTo(AlertEvent.Status.RESOLVED);
    }

    @Test
    void expiredWorkerCannotOverwriteTheRecoveredResult() {
        var episode = new AlertEvent("6d11a7ca00fc4540", "FrequentRestarts", "demo-crash", "demo-crash-1",
                AlertEvent.Severity.CRITICAL, Instant.parse("2026-08-15T15:04:00Z"), null, false);
        var id = queue.enqueue(episodes.insertEpisode(episode).orElseThrow());
        var first = queue.claim().orElseThrow();
        jdbc.sql("UPDATE investigation SET lease_until = now() - interval '1 second' WHERE id = :id")
                .param("id", id).update();

        var second = queue.claim().orElseThrow();

        assertThat(second.id()).isEqualTo(first.id());
        assertThat(first.firstAttempt()).isTrue();
        assertThat(queue.finish(first, Investigation.Status.FAILED, "mock", null, "expired")).isFalse();
        assertThat(queue.finish(second, Investigation.Status.COMPLETED, "mock", "{\"summary\":\"Test\"}", null)).isTrue();
        assertThat(investigations.findById(id).orElseThrow().report).contains("Test");
    }

    @Test
    void concurrentWorkersClaimDifferentJobs() throws Exception {
        jdbc.sql("UPDATE investigation SET status = 'FAILED' WHERE status IN ('QUEUED','PROCESSING')").update();
        var start = Instant.parse("2026-08-15T16:00:00Z");
        for (int i = 0; i < 4; i++) {
            var episode = new AlertEvent("cc1111111111111" + i, "HighHttp5xx", "payment-service", null,
                    AlertEvent.Severity.CRITICAL, start.plusSeconds(i), null, false);
            queue.enqueue(episodes.insertEpisode(episode).orElseThrow());
        }
        try (var executor = Executors.newFixedThreadPool(4)) {
            var claims = new java.util.ArrayList<java.util.concurrent.Future<java.util.Optional<InvestigationQueue.Job>>>();
            for (int i = 0; i < 4; i++) claims.add(executor.submit(queue::claim));
            var ids = new java.util.HashSet<UUID>();
            for (var claim : claims) ids.add(claim.get(10, TimeUnit.SECONDS).orElseThrow().id());
            assertThat(ids).hasSize(4);
        }
        assertThat(queue.claim()).isEmpty();
    }

    private void deliver(String status, String fingerprint, Instant start, Instant end) {
        var labels = Map.of("alertname", "HighHttp5xx", "service_name", "payment-service", "severity", "critical");
        alerts.accept(new AlertController.Webhook(
                List.of(new AlertController.Notification(status, fingerprint, start, end, labels))));
    }

    private List<UUID> episodeIds(String fingerprint) {
        return jdbc.sql("SELECT id FROM incident WHERE fingerprint = :fingerprint ORDER BY started_at")
                .param("fingerprint", fingerprint).query(UUID.class).list();
    }
}
