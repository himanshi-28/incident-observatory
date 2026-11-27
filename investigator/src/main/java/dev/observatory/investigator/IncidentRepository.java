package dev.observatory.investigator;

import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

interface IncidentRepository extends JpaRepository<Incident, UUID> {
    @Query("""
            SELECT i FROM Incident i
            WHERE (:status IS NULL OR i.status = :status) AND (:severity IS NULL OR i.severity = :severity)
            """)
    Page<Incident> search(AlertEvent.Status status, AlertEvent.Severity severity, Pageable page);

    @Query("SELECT i.status, i.severity, COUNT(i) FROM Incident i GROUP BY i.status, i.severity")
    List<Object[]> counts();
}
