package dev.observatory.investigator;

import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

class EvidenceReferencePolicyTest {
    private final EvidenceReferencePolicy policy = new DefaultEvidenceReferencePolicy();
    private final List<Evidence.Item> evidence = List.of(new Evidence.Item(
            "E1", Evidence.Kind.ERROR, "payment-service", Instant.EPOCH, "Payment failed", null, null));

    @Test
    void rejectsAnIdOutsideTheSuppliedEvidenceEvenForAnInsufficientReport() {
        assertThatIllegalArgumentException().isThrownBy(() -> policy.validate(report(false, List.of("E99")), evidence));
        assertThatIllegalArgumentException().isThrownBy(() -> policy.validate(report(true, List.of("E99")), evidence));
    }

    @Test
    void requiresEvidenceForAProbableCause() {
        assertThatIllegalArgumentException().isThrownBy(() -> policy.validate(report(false, List.of()), evidence));
    }

    @Test
    void rejectsRepeatedCitations() {
        assertThatIllegalArgumentException().isThrownBy(
                () -> policy.validate(report(false, List.of("E1", "E1")), evidence));
    }

    @Test
    void acceptsSuppliedCitationsAndAllowsAnInsufficientReportWithoutCitations() {
        policy.validate(report(false, List.of("E1")), evidence);
        policy.validate(report(true, List.of("E1")), evidence);
        policy.validate(AnalysisReport.insufficient(), List.of());
    }

    private AnalysisReport report(boolean insufficient, List<String> citations) {
        return new AnalysisReport(insufficient, "Payment investigation", insufficient ? "" : "Processor failure",
                citations, List.of("payment-service"), List.of(), List.of());
    }
}
