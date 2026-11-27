package dev.observatory.investigator;

import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

interface InvestigationRepository extends JpaRepository<Investigation, UUID> {
    Page<Investigation> findByIncidentId(UUID incidentId, Pageable pageable);
}
