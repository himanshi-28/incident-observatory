package dev.observatory.investigator;

import java.time.Instant;
import java.util.UUID;
import jakarta.persistence.*;

@Entity
@Table(name = "incident")
class Incident {
    @Id UUID id;
    String fingerprint;
    String alertName;
    String serviceName;
    String pod;
    @Enumerated(EnumType.STRING) AlertEvent.Severity severity;
    @Enumerated(EnumType.STRING) AlertEvent.Status status;
    Instant startedAt;
    Instant resolvedAt;
    Instant createdAt;
    Instant updatedAt;

    protected Incident() {}

    View view() {
        return new View(id, fingerprint, alertName, serviceName, pod, severity, status,
                startedAt, resolvedAt, createdAt, updatedAt);
    }

    record View(UUID id, String alertFingerprint, String alertName, String serviceName, String pod,
                AlertEvent.Severity severity, AlertEvent.Status status, Instant startedAt,
                Instant resolvedAt, Instant createdAt, Instant updatedAt) {}
}
