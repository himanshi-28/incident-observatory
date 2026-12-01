package dev.observatory.investigator;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Scores an analysis provider against labelled incidents in {@code eval/cases.json}. Each case marks which
 * evidence explains the alert. A report is correct when it says "insufficient" for an unexplained case, or
 * cites at least one cause item for an explained one. Any citation or service outside the evidence counts as
 * an invalid report, which the worker would refuse to save.
 *
 * <p>The mock provider runs in every build as a regression guard. Gemini runs only when
 * {@code EVAL_PROVIDER=gemini} and {@code GEMINI_API_KEY} are set, because it calls a paid API.
 */
class ProviderEvaluationTest {
    private static final Instant START = Instant.parse("2026-08-15T15:03:00Z");
    private static final int MOCK_BASELINE = 8;
    private final JsonMapper json = new JsonMapper();

    @Test
    void mockProviderKeepsItsBaselineAndNeverCitesOutsideTheEvidence() throws IOException {
        var result = evaluate(new MockAnalysisProvider(), Duration.ZERO);
        write(result);
        assertThat(result.invalid()).isZero();
        assertThat(result.correct()).isGreaterThanOrEqualTo(MOCK_BASELINE);
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "EVAL_PROVIDER", matches = "gemini")
    void geminiNeverCitesOutsideTheEvidence() throws IOException {
        String model = System.getenv().getOrDefault("GEMINI_MODEL", "gemini-3.1-flash-lite");
        var settings = new InvestigatorSettings("http://unused", "http://unused", "observatory", "gemini", model,
                System.getenv().getOrDefault("GEMINI_API_KEY", ""), Duration.ofMinutes(5), Duration.ofMinutes(2));
        var result = evaluate(new GeminiAnalysisProvider(settings, json), Duration.ofSeconds(4));
        write(result);
        assertThat(result.invalid()).isZero();
    }

    private Result evaluate(AnalysisProvider provider, Duration pause) throws IOException {
        List<Case> cases;
        try (var input = getClass().getResourceAsStream("/eval/cases.json")) {
            cases = json.readValue(input, new TypeReference<List<Case>>() {});
        }
        var references = new DefaultEvidenceReferencePolicy();
        var rows = new ArrayList<Row>();
        for (Case c : cases) {
            var samples = c.evidence().stream().map(e -> new Evidence.Sample(e.kind(), e.service(),
                    START.plusSeconds(e.offsetSeconds()), e.text(), null, null)).toList();
            var items = Evidence.prepare(samples, json);
            Set<String> causeIds = new HashSet<>();
            for (var e : c.evidence()) {
                if (!e.isCause()) continue;
                String text = Evidence.redact(e.text());
                items.stream().filter(i -> i.service().equals(e.service()) && i.kind() == e.kind() && i.text().equals(text))
                        .forEach(i -> causeIds.add(i.id()));
            }
            var incident = new Incident();
            incident.alertName = c.alert();
            incident.serviceName = c.service();
            incident.pod = c.pod();
            incident.startedAt = START;
            String outcome;
            String detail;
            try {
                var report = provider.analyze(incident, items);
                var observed = new HashSet<String>();
                observed.add(c.service());
                items.forEach(i -> observed.add(i.service()));
                report.validateShape(observed);
                references.validate(report, items);
                boolean correct = "insufficient".equals(c.expect())
                        ? report.insufficientEvidence()
                        : !report.insufficientEvidence() && report.supportingEvidenceIds().stream().anyMatch(causeIds::contains);
                outcome = correct ? "correct" : "wrong";
                detail = report.insufficientEvidence() ? "insufficient evidence"
                        : "cited " + report.supportingEvidenceIds() + ": " + report.probableRootCause();
            } catch (IllegalArgumentException e) {
                outcome = "invalid";
                detail = e.getMessage();
            } catch (AnalysisProvider.Failure e) {
                outcome = "error";
                detail = e.getMessage();
            }
            rows.add(new Row(c.name(), c.expect(), outcome, detail));
            if (!pause.isZero()) sleep(pause);
        }
        return new Result(provider.modelName(), rows);
    }

    private static void write(Result result) throws IOException {
        var out = new StringBuilder("# Provider evaluation: ").append(result.provider()).append("\n\n")
                .append("Correct: %d of %d. Invalid (rejected) reports: %d. Provider errors: %d.%n%n"
                        .formatted(result.correct(), result.rows().size(), result.invalid(), result.errors()))
                .append("| Case | Expected | Outcome | Report |\n| --- | --- | --- | --- |\n");
        for (Row row : result.rows()) {
            out.append("| %s | %s | %s | %s |%n".formatted(row.name(), row.expect(), row.outcome(),
                    row.detail().replace("|", "\\|").replace("\n", " ")));
        }
        Path dir = Path.of("target", "eval");
        Files.createDirectories(dir);
        Files.writeString(dir.resolve(result.provider() + ".md"), out);
        System.out.println(out);
    }

    private static void sleep(Duration pause) {
        try {
            Thread.sleep(pause);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    record Case(String name, String description, String alert, String service, String pod, String expect,
                List<EvidenceCase> evidence) {}
    record EvidenceCase(Evidence.Kind kind, String service, long offsetSeconds, String text, Boolean cause) {
        boolean isCause() { return Boolean.TRUE.equals(cause); }
    }
    record Row(String name, String expect, String outcome, String detail) {}
    record Result(String provider, List<Row> rows) {
        long correct() { return rows.stream().filter(r -> r.outcome().equals("correct")).count(); }
        long invalid() { return rows.stream().filter(r -> r.outcome().equals("invalid")).count(); }
        long errors() { return rows.stream().filter(r -> r.outcome().equals("error")).count(); }
    }
}
