CREATE TABLE incident (
    id uuid PRIMARY KEY,
    fingerprint varchar(16) NOT NULL,
    alert_name varchar(60) NOT NULL,
    service_name varchar(63) NOT NULL,
    pod varchar(253),
    severity varchar(16) NOT NULL CHECK (severity IN ('WARNING', 'CRITICAL')),
    status varchar(16) NOT NULL CHECK (status IN ('OPEN', 'RESOLVED')),
    started_at timestamptz NOT NULL,
    resolved_at timestamptz,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    UNIQUE (fingerprint, started_at),
    CHECK ((status = 'RESOLVED') = (resolved_at IS NOT NULL)),
    CHECK (resolved_at IS NULL OR resolved_at >= started_at)
);
CREATE INDEX incident_history ON incident (created_at DESC, id DESC);
CREATE INDEX incident_filtered_history ON incident (status, severity, created_at DESC);

CREATE TABLE investigation (
    id uuid PRIMARY KEY,
    incident_id uuid NOT NULL REFERENCES incident (id),
    status varchar(24) NOT NULL CHECK (status IN ('QUEUED','PROCESSING','COMPLETED','INSUFFICIENT_EVIDENCE','FAILED')),
    model_name varchar(100),
    report jsonb,
    failure_reason varchar(160),
    created_at timestamptz NOT NULL DEFAULT now(),
    completed_at timestamptz,
    lease_id uuid,
    lease_until timestamptz,
    claim_count integer NOT NULL DEFAULT 0
);
CREATE INDEX investigation_history ON investigation (incident_id, created_at DESC, id DESC);
CREATE INDEX investigation_pending ON investigation (created_at)
    WHERE status IN ('QUEUED', 'PROCESSING');
CREATE UNIQUE INDEX investigation_single_active ON investigation (incident_id)
    WHERE status IN ('QUEUED', 'PROCESSING');
