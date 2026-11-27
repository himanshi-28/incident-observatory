package dev.observatory.investigator;

import java.util.List;

interface AnalysisProvider {
    AnalysisReport analyze(Incident incident, List<Evidence.Item> evidence);
    String modelName();

    class Failure extends RuntimeException {
        Failure(String reason) {
            super(reason);
        }
    }
}
