package dev.observatory.investigator;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;

@Component
@Profile("!portfolio")
class TelemetryClient {
    private static final Logger log = LoggerFactory.getLogger(TelemetryClient.class);
    private final RestClient prometheus;
    private final RestClient loki;
    private final KubernetesEvidence kubernetes;
    private final InvestigatorSettings settings;

    TelemetryClient(InvestigatorSettings settings, KubernetesEvidence kubernetes) {
        this.settings = settings;
        this.kubernetes = kubernetes;
        prometheus = InvestigationConfig.client(settings.prometheusUrl(), Duration.ofSeconds(4), null).build();
        loki = InvestigationConfig.client(settings.lokiUrl(), Duration.ofSeconds(4), null).build();
    }

    Result collect(Incident incident, Instant now) {
        Instant end = incident.startedAt.plus(settings.lookahead());
        if (end.isAfter(now)) end = now;
        Instant start = incident.startedAt.minus(settings.lookback());
        List<Evidence.Sample> samples = new ArrayList<>();
        List<String> unavailable = new ArrayList<>();
        if (end.isBefore(start)) return new Result(samples, List.of("Incident window is in the future"));
        try {
            samples.addAll(metrics(incident, start, end));
        } catch (RuntimeException e) {
            unavailable.add("Prometheus");
            log.warn("Prometheus evidence unavailable for {}", incident.id);
        }
        try {
            var related = incident.serviceName.equals("order-service")
                    ? List.of("order-service", "payment-service") : List.of(incident.serviceName);
            samples.addAll(logs(related, incident.pod, start, end));
        } catch (RuntimeException e) {
            unavailable.add("Loki");
            log.warn("Loki evidence unavailable for {}", incident.id);
        }
        if (incident.pod != null) {
            try {
                samples.addAll(kubernetes.collect(incident, start, end));
            } catch (RuntimeException e) {
                unavailable.add("Kubernetes");
                log.warn("Kubernetes evidence unavailable for {}", incident.id);
            }
        }
        return new Result(samples, unavailable);
    }

    private List<Evidence.Sample> metrics(Incident incident, Instant start, Instant end) {
        String metric = switch (incident.alertName) {
            case "HighHttp5xx" -> "demo:http_5xx_ratio";
            case "HighHttpLatency" -> "demo:http_p95_seconds";
            case "HighCpu" -> "demo:container_cpu_limit_ratio";
            case "HighMemory" -> "demo:container_memory_limit_ratio";
            case "FrequentRestarts" -> "demo:container_restarts_5m";
            default -> throw new IllegalArgumentException("Unsupported alert");
        };
        String scope = "service_name=\"" + incident.serviceName + "\"";
        if (incident.pod != null) scope += ",pod=\"" + incident.pod + "\"";
        String query = metric + "{" + scope + "}";
        JsonNode response = prometheus.get().uri(b -> b.path("/api/v1/query_range")
                .queryParam("query", "{query}").queryParam("start", start.getEpochSecond())
                .queryParam("end", end.getEpochSecond()).queryParam("step", "15s").build(query))
                .retrieve().body(JsonNode.class);
        if (response == null || !"success".equals(response.path("status").asText())) {
            throw new IllegalStateException("Prometheus query failed");
        }
        List<Evidence.Sample> result = new ArrayList<>();
        for (JsonNode series : response.path("data").path("result")) {
            JsonNode peak = null;
            double highest = Double.NEGATIVE_INFINITY;
            for (JsonNode point : series.path("values")) {
                double value = Double.parseDouble(point.path(1).asText());
                if (Double.isFinite(value) && value >= highest) {
                    peak = point;
                    highest = value;
                }
            }
            if (peak != null) {
                String pod = series.path("metric").path("pod").asText("");
                result.add(new Evidence.Sample(Evidence.Kind.METRIC, incident.serviceName,
                        Instant.ofEpochSecond(peak.path(0).asLong()),
                        metric + " peak " + highest + (pod.isEmpty() ? "" : " for pod " + pod), null, null));
            }
        }
        return result;
    }

    private List<Evidence.Sample> logs(List<String> services, String pod, Instant start, Instant end) {
        String selector = "{service_name=~\"" + String.join("|", services) + "\"}";
        if (pod != null) selector += " | k8s_pod_name=\"" + pod + "\"";
        String query = selector + " | severity_text=~\"ERROR|WARN|FATAL\"";
        JsonNode response = loki.get().uri(b -> b.path("/loki/api/v1/query_range")
                .queryParam("query", "{query}").queryParam("start", nanos(start)).queryParam("end", nanos(end))
                .queryParam("limit", 80).queryParam("direction", "backward").build(query))
                .retrieve().body(JsonNode.class);
        if (response == null || !"success".equals(response.path("status").asText())) {
            throw new IllegalStateException("Loki query failed");
        }
        List<Evidence.Sample> result = new ArrayList<>();
        for (JsonNode stream : response.path("data").path("result")) {
            JsonNode labels = stream.path("stream");
            String service = labels.path("service_name").asText();
            if (!services.contains(service)) continue;
            for (JsonNode row : stream.path("values")) {
                JsonNode metadata = row.path(2);
                String severity = metadata.path("severity_text").asText(labels.path("severity_text").asText());
                if (!List.of("ERROR", "WARN", "FATAL").contains(severity)) continue;
                long ts = Long.parseLong(row.path(0).asText());
                result.add(new Evidence.Sample("WARN".equals(severity) ? Evidence.Kind.WARN : Evidence.Kind.ERROR,
                        service, Instant.ofEpochSecond(ts / 1_000_000_000L, ts % 1_000_000_000L),
                        row.path(1).asText(), metadata.path("trace_id").asText(labels.path("trace_id").asText("")),
                        metadata.path("request_id").asText(labels.path("request_id").asText(""))));
            }
        }
        return result;
    }

    private static long nanos(Instant value) {
        return value.getEpochSecond() * 1_000_000_000L + value.getNano();
    }

    record Result(List<Evidence.Sample> samples, List<String> unavailable) {}
}
