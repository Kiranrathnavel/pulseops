package io.pulseops.common.events;

import io.pulseops.common.domain.AlertSeverity;
import io.pulseops.common.domain.IncidentPriority;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

public record AlertEvaluatedEvent(
        UUID alertId,
        String eventId,
        Instant occurredAt,
        Instant evaluatedAt,
        String source,
        String alertName,
        AlertSeverity severity,
        String alertFingerprint,
        Map<String, String> labels,
        UUID matchedRuleId,
        String matchedRuleName,
        IncidentPriority assignedPriority,
        Integer dedupWindowSeconds,
        UUID escalationPolicyId
) {
    public static final String EVENT_TYPE = "AlertEvaluatedEvent";
}
