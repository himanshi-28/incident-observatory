package dev.observatory.investigator;

import java.time.Instant;
import java.util.UUID;
import jakarta.persistence.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import tools.jackson.databind.JsonNode;

@Entity
@Table(name = "investigation")
class Investigation {
    @Id UUID id;
    UUID incidentId;
    @Enumerated(EnumType.STRING) Status status;
    String modelName;
    @JdbcTypeCode(SqlTypes.JSON) String report;
    String failureReason;
    Instant createdAt;
    Instant completedAt;

    protected Investigation() {}

    enum Status { QUEUED, PROCESSING, COMPLETED, INSUFFICIENT_EVIDENCE, FAILED }

    record View(UUID id, UUID incidentId, Status status, String modelName, JsonNode report,
                String failureReason, Instant createdAt, Instant completedAt) {}
}
