package dev.observatory.investigator;

import java.util.List;

final class MockAnalysisProvider implements AnalysisProvider {
    @Override
    public AnalysisReport analyze(Incident incident, List<Evidence.Item> evidence) {
        for (Evidence.Item item : evidence) {
            String hypothesis = hypothesis(incident.alertName, item);
            if (hypothesis == null) continue;
            var services = incident.serviceName.equals(item.service())
                    ? List.of(incident.serviceName) : List.of(incident.serviceName, item.service());
            return new AnalysisReport(false, incident.alertName + " for " + incident.serviceName, hypothesis,
                    List.of(item.id()), services,
                    List.of("Compare the cited evidence with the alert window and confirm the cause before acting."),
                    List.of());
        }
        return AnalysisReport.insufficient();
    }

    private String hypothesis(String alert, Evidence.Item item) {
        String text = item.text();
        if ((item.kind() == Evidence.Kind.POD || item.kind() == Evidence.Kind.EVENT)
                && ("FrequentRestarts".equals(alert) || "HighMemory".equals(alert))) {
            if (text.contains("OOMKilled")) return "The container may have exceeded its memory limit.";
            if (text.contains("CrashLoopBackOff") || text.contains("BackOff")) {
                return "A repeatedly failing container process may be causing restart backoff.";
            }
        }
        if ("HighHttpLatency".equals(alert) && item.kind() == Evidence.Kind.WARN
                && text.contains("delaying responses")) {
            return "A delay in Payment Service may explain the elevated latency.";
        }
        if ("HighHttp5xx".equals(alert) && item.kind() == Evidence.Kind.ERROR) {
            if (text.contains("payment processor returned an internal failure")) {
                return "The Payment Service reported an internal processing failure.";
            }
            if (text.contains("Payment returned HTTP")) {
                return "A failed downstream payment request may have caused the Order Service error.";
            }
        }
        return null;
    }

    @Override
    public String modelName() {
        return "mock-v1";
    }
}
