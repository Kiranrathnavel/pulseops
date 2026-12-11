package io.pulseops.rules.service;

import io.pulseops.common.domain.AlertSeverity;
import io.pulseops.common.events.AlertReceivedEvent;
import io.pulseops.rules.api.dto.RuleResponse;
import org.springframework.stereotype.Component;

import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

/**
 * Evaluates incoming alerts against active rules ordered by rank ascending.
 */
@Component
public class RuleEvaluator {

    private static final int MAX_REGEX_LENGTH = 256;
    private static final int MAX_PATTERN_CACHE_SIZE = 512;
    private final ConcurrentHashMap<String, Pattern> patternCache = new ConcurrentHashMap<>();

    public Optional<RuleResponse> evaluate(AlertReceivedEvent alert, List<RuleResponse> rules) {
        if (alert == null || rules == null || rules.isEmpty()) {
            return Optional.empty();
        }

        return rules.stream()
                .filter(RuleResponse::active)
                .sorted(Comparator.comparingInt(RuleResponse::rank)
                        .thenComparing(RuleResponse::createdAt, Comparator.nullsLast(Comparator.naturalOrder())))
                .filter(rule -> matches(rule, alert))
                .findFirst();
    }

    public boolean matches(RuleResponse rule, AlertReceivedEvent alert) {
        return matchesPattern(rule.sourcePattern(), alert.source())
                && matchesSeverity(rule.severityPattern(), alert.severity())
                && matchesLabels(rule.labelConditions(), alert.labels());
    }

    private boolean matchesSeverity(String severityPattern, AlertSeverity severity) {
        if (severityPattern == null || severityPattern.isBlank() || "*".equals(severityPattern.trim())) {
            return true;
        }
        if (severity == null) {
            return false;
        }
        String target = severity.name();
        for (String token : severityPattern.split("[,|]")) {
            if (target.equalsIgnoreCase(token.trim())) {
                return true;
            }
        }
        return false;
    }

    private boolean matchesLabels(Map<String, String> conditions, Map<String, String> labels) {
        if (conditions == null || conditions.isEmpty()) {
            return true;
        }
        if (labels == null || labels.isEmpty()) {
            return false;
        }
        for (Map.Entry<String, String> condition : conditions.entrySet()) {
            String actual = labels.get(condition.getKey());
            if (!matchesPattern(condition.getValue(), actual)) {
                return false;
            }
        }
        return true;
    }

    private boolean matchesPattern(String expectedPattern, String actualValue) {
        if (expectedPattern == null || expectedPattern.isBlank() || "*".equals(expectedPattern.trim())) {
            return true;
        }
        if (actualValue == null) {
            return false;
        }
        String trimmed = expectedPattern.trim();
        if (trimmed.startsWith("re:")) {
            String regex = trimmed.substring(3);
            return regex.length() <= MAX_REGEX_LENGTH
                    && compileCached(regex).matcher(actualValue).matches();
        }
        if (trimmed.contains("*") || trimmed.contains("?")) {
            String regex = globToRegex(trimmed);
            return compileCached(regex).matcher(actualValue).matches();
        }
        return trimmed.toLowerCase(Locale.ROOT).equals(actualValue.trim().toLowerCase(Locale.ROOT));
    }

    private Pattern compileCached(String regex) {
        if (patternCache.size() >= MAX_PATTERN_CACHE_SIZE && !patternCache.containsKey(regex)) {
            patternCache.clear();
        }
        return patternCache.computeIfAbsent(regex, key -> Pattern.compile(key, Pattern.CASE_INSENSITIVE));
    }

    private String globToRegex(String glob) {
        StringBuilder sb = new StringBuilder("^");
        for (int i = 0; i < glob.length(); i++) {
            char ch = glob.charAt(i);
            switch (ch) {
                case '*' -> sb.append(".*");
                case '?' -> sb.append('.');
                case '.', '(', ')', '+', '|', '^', '$', '@', '%', '\\', '[', ']', '{', '}' ->
                        sb.append('\\').append(ch);
                default -> sb.append(ch);
            }
        }
        sb.append('$');
        return sb.toString();
    }
}
