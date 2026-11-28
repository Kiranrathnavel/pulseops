package io.pulseops.rules.api.dto;

import io.pulseops.common.domain.IncidentPriority;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

public record RuleResponse(
        UUID id,
        String name,
        int rank,
        String scope,
        String sourcePattern,
        String severityPattern,
        Map<String, String> labelConditions,
        IncidentPriority priorityMapping,
        int dedupWindowSeconds,
        UUID escalationPolicyId,
        boolean active,
        String createdBy,
        Instant createdAt,
        Instant updatedAt,
        long version
) {
}
