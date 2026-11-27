package dev.observatory.investigator;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("investigator")
record InvestigatorSettings(String prometheusUrl, String lokiUrl, String namespace, String aiProvider,
                            String geminiModel, String geminiKey, Duration lookback, Duration lookahead) {
    InvestigatorSettings {
        if (!java.util.Set.of("mock", "gemini").contains(aiProvider)
                || !namespace.matches("[a-z0-9]([-a-z0-9]*[a-z0-9])?")
                || !geminiModel.matches("[a-zA-Z0-9._-]{1,100}")
                || lookback.isNegative() || lookback.compareTo(Duration.ofHours(1)) > 0
                || lookahead.isNegative() || lookahead.compareTo(Duration.ofMinutes(10)) > 0) {
            throw new IllegalArgumentException("Invalid investigator settings");
        }
    }
}
