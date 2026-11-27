package dev.observatory.investigator;

import java.util.List;
import java.util.Set;

record AnalysisReport(boolean insufficientEvidence, String summary, String probableRootCause,
                      List<String> supportingEvidenceIds, List<String> affectedServices,
                      List<String> suggestedRemediation, List<String> alternativeExplanations) {
    void validateShape(Set<String> observedServices) {
        if (summary == null || summary.isBlank() || summary.length() > 450
                || probableRootCause == null || probableRootCause.length() > 450
                || insufficientEvidence != probableRootCause.isBlank()
                || !validList(supportingEvidenceIds, 12, 12)
                || !validList(affectedServices, 4, 63)
                || !observedServices.containsAll(affectedServices)
                || !validList(suggestedRemediation, 6, 450)
                || !validList(alternativeExplanations, 5, 450)) {
            throw new IllegalArgumentException("Invalid analysis report fields");
        }
    }

    AnalysisReport sanitized() {
        return new AnalysisReport(insufficientEvidence, Evidence.redact(summary), Evidence.redact(probableRootCause),
                supportingEvidenceIds, affectedServices, suggestedRemediation.stream().map(Evidence::redact).toList(),
                alternativeExplanations.stream().map(Evidence::redact).toList());
    }

    static AnalysisReport insufficient() {
        return new AnalysisReport(true, "The available evidence does not establish a probable cause.", "",
                List.of(), List.of(), List.of(), List.of());
    }

    private static boolean validList(List<String> values, int max, int length) {
        return values != null && values.size() <= max
                && values.stream().allMatch(value -> value != null && !value.isBlank() && value.length() <= length);
    }
}
