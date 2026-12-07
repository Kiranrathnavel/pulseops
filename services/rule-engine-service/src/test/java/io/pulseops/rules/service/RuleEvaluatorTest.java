package io.pulseops.rules.service;

import io.pulseops.common.domain.AlertSeverity;
import io.pulseops.common.domain.IncidentPriority;
import io.pulseops.common.events.AlertReceivedEvent;
import io.pulseops.rules.api.dto.RuleResponse;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class RuleEvaluatorTest {

    private final RuleEvaluator evaluator = new RuleEvaluator();

    @Test
    void selectsLowestRankActiveMatchingRule() {
        RuleResponse inactiveBest = rule("inactive-p1", 1, "prometheus", "CRITICAL", Map.of(), IncidentPriority.P1, false);
        RuleResponse generalCatchAll = rule("catch-all-p3", 20, "*", "*", Map.of(), IncidentPriority.P3, true);
        RuleResponse specificRule = rule("prod-checkout-p1", 5, "prom*", "CRITICAL,HIGH",
                Map.of("service", "checkout*", "env", "re:prod|staging"), IncidentPriority.P1, true);

        AlertReceivedEvent alert = sampleAlert("prometheus", AlertSeverity.CRITICAL,
                Map.of("service", "checkout-api", "env", "prod"));

        Optional<RuleResponse> match = evaluator.evaluate(alert, List.of(generalCatchAll, inactiveBest, specificRule));

        assertThat(match).isPresent();
        assertThat(match.get().name()).isEqualTo("prod-checkout-p1");
        assertThat(match.get().priorityMapping()).isEqualTo(IncidentPriority.P1);
    }

    @Test
    void returnsEmptyWhenLabelsOrSeverityDoNotMatch() {
        RuleResponse rule = rule("db-only", 1, "prometheus", "CRITICAL",
                Map.of("tier", "database"), IncidentPriority.P1, true);

        AlertReceivedEvent wrongSeverity = sampleAlert("prometheus", AlertSeverity.WARNING, Map.of("tier", "database"));
        AlertReceivedEvent missingLabel = sampleAlert("prometheus", AlertSeverity.CRITICAL, Map.of("tier", "cache"));

        assertThat(evaluator.evaluate(wrongSeverity, List.of(rule))).isEmpty();
        assertThat(evaluator.evaluate(missingLabel, List.of(rule))).isEmpty();
    }

    @Test
    void matchesPipeDelimitedSeverityPatternAsWellAsCommaDelimited() {
        RuleResponse pipeRule = rule("pipe-rule", 1, "prometheus", "CRITICAL|HIGH",
                Map.of(), IncidentPriority.P1, true);

        AlertReceivedEvent highAlert = sampleAlert("prometheus", AlertSeverity.HIGH, Map.of());
        AlertReceivedEvent infoAlert = sampleAlert("prometheus", AlertSeverity.INFO, Map.of());

        assertThat(evaluator.evaluate(highAlert, List.of(pipeRule))).isPresent();
        assertThat(evaluator.evaluate(infoAlert, List.of(pipeRule))).isEmpty();
    }

    private RuleResponse rule(
            String name,
            int rank,
            String sourcePattern,
            String severityPattern,
            Map<String, String> labels,
            IncidentPriority priority,
            boolean active) {
        Instant now = Instant.parse("2026-11-28T10:00:00Z");
        return new RuleResponse(
                UUID.randomUUID(),
                name,
                rank,
                "default",
                sourcePattern,
                severityPattern,
                labels,
                priority,
                300,
                null,
                active,
                "admin@pulseops.io",
                now,
                now,
                0L
        );
    }

    private AlertReceivedEvent sampleAlert(String source, AlertSeverity severity, Map<String, String> labels) {
        return new AlertReceivedEvent(
                UUID.randomUUID(),
                "evt-" + UUID.randomUUID(),
                Instant.parse("2026-11-28T10:00:00Z"),
                Instant.parse("2026-11-28T10:00:01Z"),
                source,
                "HighErrorRate",
                severity,
                "fp-123",
                labels,
                Map.of()
        );
    }
}
