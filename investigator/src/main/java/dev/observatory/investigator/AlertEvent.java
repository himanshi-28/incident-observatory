package dev.observatory.investigator;

import java.time.Instant;
import java.util.Set;

record AlertEvent(String fingerprint, String name, String service, String pod,
                  Severity severity, Instant start, Instant end, boolean resolved) {
    static final Set<String> SERVICES = Set.of("order-service", "payment-service", "demo-oom", "demo-crash");
    static final Set<String> ALERTS = Set.of("HighHttp5xx", "HighHttpLatency", "HighCpu",
            "HighMemory", "FrequentRestarts");

    enum Severity { WARNING, CRITICAL }
    enum Status { OPEN, RESOLVED }
}
