package dev.observatory.investigator;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.security.cert.CertificateFactory;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManagerFactory;

import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;
import tools.jackson.databind.JsonNode;

@Component
@Profile("!portfolio")
class KubernetesEvidence {
    private static final Path ACCOUNT = Path.of("/var/run/secrets/kubernetes.io/serviceaccount");
    private final InvestigatorSettings settings;
    private final RestClient api;

    KubernetesEvidence(InvestigatorSettings settings) {
        this.settings = settings;
        api = Files.isRegularFile(ACCOUNT.resolve("ca.crt"))
                ? InvestigationConfig.client("https://kubernetes.default.svc", Duration.ofSeconds(4), ssl()).build()
                : null;
    }

    List<Evidence.Sample> collect(Incident incident, Instant start, Instant end) {
        if (api == null) return List.of();
        String token = token();
        String namespace = settings.namespace();
        List<Evidence.Sample> result = new ArrayList<>();
        try {
            JsonNode pod = api.get().uri("/api/v1/namespaces/{namespace}/pods/{pod}", namespace, incident.pod)
                    .headers(headers -> headers.setBearerAuth(token)).retrieve().body(JsonNode.class);
            if (pod != null) {
                for (JsonNode container : pod.path("status").path("containerStatuses")) {
                    String text = "Current pod snapshot for " + incident.pod + ", container "
                            + container.path("name").asText() + ", restart count " + container.path("restartCount").asInt()
                            + ", waiting reason " + container.path("state").path("waiting").path("reason").asText("none")
                            + ", last termination " + container.path("lastState").path("terminated").path("reason").asText("none");
                    result.add(new Evidence.Sample(Evidence.Kind.POD, incident.serviceName, Instant.now(), text, null, null));
                }
            }
        } catch (RestClientResponseException e) {
            if (e.getStatusCode().value() != 404) throw e;
        }

        JsonNode events = api.get().uri(b -> b.path("/api/v1/namespaces/{namespace}/events")
                .queryParam("fieldSelector", "{selector}").queryParam("limit", 30)
                .build(namespace, "involvedObject.kind=Pod,involvedObject.name=" + incident.pod))
                .headers(headers -> headers.setBearerAuth(token)).retrieve().body(JsonNode.class);
        if (events == null) return result;
        for (JsonNode event : events.path("items")) {
            if (!"Warning".equals(event.path("type").asText())) continue;
            String timestamp = event.path("series").path("lastObservedTime").asText(
                    event.path("lastTimestamp").asText(event.path("metadata").path("creationTimestamp").asText()));
            if (timestamp.isBlank()) continue;
            Instant at = Instant.parse(timestamp);
            if (at.isBefore(start) || at.isAfter(end)) continue;
            result.add(new Evidence.Sample(Evidence.Kind.EVENT, incident.serviceName, at,
                    event.path("reason").asText() + ": " + event.path("message").asText(), null, null));
        }
        return result;
    }

    private static String token() {
        try {
            return Files.readString(ACCOUNT.resolve("token")).trim();
        } catch (IOException e) {
            throw new IllegalStateException("Unable to read Kubernetes service account token", e);
        }
    }

    private static SSLContext ssl() {
        try (var input = Files.newInputStream(ACCOUNT.resolve("ca.crt"))) {
            var certificates = CertificateFactory.getInstance("X.509").generateCertificates(input);
            var store = KeyStore.getInstance(KeyStore.getDefaultType());
            store.load(null, null);
            int index = 0;
            for (var certificate : certificates) store.setCertificateEntry("cluster-" + index++, certificate);
            var managers = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
            managers.init(store);
            SSLContext context = SSLContext.getInstance("TLS");
            context.init(null, managers.getTrustManagers(), null);
            return context;
        } catch (IOException | GeneralSecurityException e) {
            throw new IllegalStateException("Unable to load the Kubernetes CA", e);
        }
    }
}
