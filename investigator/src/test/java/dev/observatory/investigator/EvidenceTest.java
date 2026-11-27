package dev.observatory.investigator;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;

class EvidenceTest {
    private final JsonMapper json = JsonMapper.builder().findAndAddModules().build();

    @Test
    void masksBeforeDeduplicationAndKeepsErrorsBeforeWarnings() {
        var now = Instant.parse("2026-08-15T15:03:00Z");
        var safe = Evidence.prepare(List.of(
                new Evidence.Sample(Evidence.Kind.WARN, "payment-service", now, "Queue backing up", null, null),
                new Evidence.Sample(Evidence.Kind.ERROR, "payment-service", now, "Failed password=hunter123", null, null),
                new Evidence.Sample(Evidence.Kind.ERROR, "payment-service", now, "Failed password=another", null, null)), json);

        assertThat(safe).extracting(Evidence.Item::text)
                .containsExactly("Failed password=[REDACTED]", "Queue backing up");
        assertThat(safe).extracting(Evidence.Item::id).containsExactly("E1", "E2");
    }

    @Test
    void capsPayloadByUtf8BytesAsWellAsItemCount() {
        var samples = new ArrayList<Evidence.Sample>();
        for (int index = 0; index < 50; index++) {
            samples.add(new Evidence.Sample(Evidence.Kind.ERROR, "payment-service", Instant.EPOCH,
                    index + "寿".repeat(440), null, null));
        }

        var evidence = Evidence.prepare(samples, json);

        assertThat(evidence).isNotEmpty().hasSizeLessThan(30);
        assertThat(json.writeValueAsBytes(evidence).length).isLessThanOrEqualTo(16 * 1024);
    }
}
