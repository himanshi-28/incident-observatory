package dev.observatory.investigator;

import java.net.http.HttpClient;
import java.time.Duration;
import javax.net.ssl.SSLContext;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.json.JsonMapper;

@Configuration
@Profile("!portfolio")
@EnableScheduling
@EnableConfigurationProperties(InvestigatorSettings.class)
class InvestigationConfig {
    @Bean
    AnalysisProvider analysisProvider(InvestigatorSettings settings, JsonMapper json) {
        return "gemini".equals(settings.aiProvider())
                ? new GeminiAnalysisProvider(settings, json) : new MockAnalysisProvider();
    }

    static RestClient.Builder client(String baseUrl, Duration timeout, SSLContext ssl) {
        var builder = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2));
        if (ssl != null) builder.sslContext(ssl);
        var factory = new JdkClientHttpRequestFactory(builder.build());
        factory.setReadTimeout(timeout);
        return RestClient.builder().baseUrl(baseUrl).requestFactory(factory);
    }
}
