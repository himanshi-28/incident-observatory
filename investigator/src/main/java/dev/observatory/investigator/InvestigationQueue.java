package dev.observatory.investigator;

import java.util.Optional;
import java.util.UUID;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
@Profile("!portfolio")
class InvestigationQueue {
    private final JdbcClient jdbc;

    InvestigationQueue(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    UUID enqueueForExistingIncident(UUID id) {
        jdbc.sql("SELECT id FROM incident WHERE id = :id FOR UPDATE")
                .param("id", id).query(UUID.class).optional().orElseThrow(IncidentController::notFound);
        return jdbc.sql("""
                SELECT id FROM investigation WHERE incident_id = :id AND status IN ('QUEUED','PROCESSING')
                """).param("id", id).query(UUID.class).optional().orElseGet(() -> enqueue(id));
    }

    UUID enqueue(UUID incidentId) {
        UUID id = UUID.randomUUID();
        jdbc.sql("INSERT INTO investigation (id, incident_id, status) VALUES (:id, :incidentId, 'QUEUED')")
                .param("id", id).param("incidentId", incidentId).update();
        return id;
    }

    @Transactional
    public Optional<Job> claim() {
        jdbc.sql("""
                UPDATE investigation SET status = 'FAILED', failure_reason = 'Worker lease expired',
                  completed_at = now(), lease_id = NULL, lease_until = NULL
                WHERE status = 'PROCESSING' AND lease_until <= now() AND claim_count >= 2
                """).update();
        UUID leaseId = UUID.randomUUID();
        return jdbc.sql("""
                WITH next_job AS (
                  SELECT id FROM investigation
                  WHERE status = 'QUEUED' OR (status = 'PROCESSING' AND lease_until <= now() AND claim_count < 2)
                  ORDER BY created_at, id LIMIT 1 FOR UPDATE SKIP LOCKED
                )
                UPDATE investigation j SET status = 'PROCESSING', lease_id = :leaseId,
                  lease_until = now() + interval '2 minutes', claim_count = claim_count + 1
                FROM next_job WHERE j.id = next_job.id
                RETURNING j.id, j.incident_id, NOT EXISTS (SELECT 1 FROM investigation p
                  WHERE p.incident_id = j.incident_id AND p.created_at < j.created_at) AS first_attempt
                """)
                .param("leaseId", leaseId)
                .query((rs, row) -> new Job(rs.getObject("id", UUID.class),
                        rs.getObject("incident_id", UUID.class), leaseId, rs.getBoolean("first_attempt")))
                .optional();
    }

    boolean finish(Job job, Investigation.Status status, String model, String report, String reason) {
        return jdbc.sql("""
                UPDATE investigation SET status = :status, model_name = :model, report = CAST(:report AS jsonb),
                  failure_reason = :reason, completed_at = now(), lease_id = NULL, lease_until = NULL
                WHERE id = :id AND lease_id = :lease AND status = 'PROCESSING' AND lease_until > now()
                """)
                .param("id", job.id()).param("lease", job.lease()).param("status", status.name())
                .param("model", model).param("report", report).param("reason", reason)
                .update() == 1;
    }

    /** {@code firstAttempt} is false for manual re-runs, which are left out of alert-to-report timing. */
    record Job(UUID id, UUID incidentId, UUID lease, boolean firstAttempt) {}
}
