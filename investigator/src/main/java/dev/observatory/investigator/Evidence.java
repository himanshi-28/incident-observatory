package dev.observatory.investigator;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;
import tools.jackson.databind.json.JsonMapper;

final class Evidence {
    private static final int MAX_ITEMS = 30;
    private static final int MAX_BYTES = 16 * 1024;
    private static final Pattern CREDENTIAL = Pattern.compile(
            "(?i)\\b(authorization|password|passwd|api[-_ ]?key|secret|token)\\b[\\\"']?\\s*[:=]\\s*(?:bearer\\s+)?(?:\\\"[^\\\"]*\\\"|'[^']*'|[^\\s,;]+)");
    private static final Pattern TOKEN = Pattern.compile(
            "(?i)\\bBearer\\s+[^\\s,;]+|AIza[0-9a-z_-]{35}|(?:ghp_|github_pat_)[a-z0-9_]+|\\beyJ[a-z0-9_-]+\\.[a-z0-9_-]+\\.[a-z0-9_-]+");
    private static final Pattern SENSITIVE = Pattern.compile(
            "(?i)[a-z0-9._%+-]+@[a-z0-9.-]+\\.[a-z]{2,}|(?<!\\d)(?:\\d[ -]?){13,19}(?!\\d)|([a-z][a-z0-9+.-]*://)[^\\s/@]+@");

    private Evidence() {}

    enum Kind { METRIC, POD, EVENT, ERROR, WARN }
    record Sample(Kind kind, String service, Instant at, String text, String traceId, String requestId) {}
    record Item(String id, Kind kind, String service, Instant at, String text, String traceId, String requestId) {}

    static List<Item> prepare(List<Sample> samples, JsonMapper json) {
        var ordered = samples.stream().filter(sample -> sample.text() != null && !sample.text().isBlank())
                .sorted(Comparator.comparing(Sample::kind).thenComparing(Sample::at, Comparator.reverseOrder()))
                .toList();
        Set<String> seen = new HashSet<>();
        List<Item> selected = new ArrayList<>();
        int bytes = 2; // JSON array brackets
        for (Sample sample : ordered) {
            String safe = redact(sample.text());
            String key = sample.service() + ":" + sample.kind() + ":" + safe;
            if (!seen.add(key)) continue;
            var item = new Item("E" + (selected.size() + 1), sample.kind(), sample.service(), sample.at(),
                    safe, matching(sample.traceId(), "[a-f0-9]{32}"), matching(sample.requestId(), "[a-f0-9-]{36}"));
            int itemSize = json.writeValueAsString(item).getBytes(StandardCharsets.UTF_8).length + 1;
            if (bytes + itemSize > MAX_BYTES) continue;
            selected.add(item);
            bytes += itemSize;
            if (selected.size() >= MAX_ITEMS) break;
        }
        return List.copyOf(selected);
    }

    static String redact(String raw) {
        String redacted = CREDENTIAL.matcher(raw).replaceAll("$1=[REDACTED]");
        redacted = TOKEN.matcher(redacted).replaceAll("[REDACTED]");
        redacted = SENSITIVE.matcher(redacted).replaceAll("[REDACTED]");
        return redacted.substring(0, Math.min(redacted.length(), 450));
    }

    private static String matching(String value, String pattern) {
        return value != null && value.matches(pattern) ? value : null;
    }
}
