package dev.observatory.investigator;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

@Component
@Profile("!portfolio")
class DefaultEvidenceReferencePolicy implements EvidenceReferencePolicy {
    @Override
    public void validate(AnalysisReport report, List<Evidence.Item> evidence) {
        List<String> citations = report.supportingEvidenceIds();
        if (!report.insufficientEvidence() && citations.isEmpty()) {
            throw new IllegalArgumentException("A probable cause requires at least one evidence citation");
        }

        Set<String> availableIds = new HashSet<>();
        evidence.forEach(item -> availableIds.add(item.id()));
        Set<String> citedIds = new HashSet<>();
        for (String id : citations) {
            if (!availableIds.contains(id)) {
                throw new IllegalArgumentException("Citation is outside the supplied evidence");
            }
            if (!citedIds.add(id)) {
                throw new IllegalArgumentException("Duplicate evidence citation");
            }
        }
    }
}
