package dev.observatory.investigator;

import java.util.List;

@FunctionalInterface
interface EvidenceReferencePolicy {
    void validate(AnalysisReport report, List<Evidence.Item> evidence);
}
