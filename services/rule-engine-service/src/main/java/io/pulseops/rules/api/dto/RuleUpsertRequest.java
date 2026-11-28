package io.pulseops.rules.api.dto;

import io.pulseops.common.domain.IncidentPriority;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.Map;
import java.util.UUID;

public record RuleUpsertRequest(
        @NotBlank @Size(max = 150) String name,
        @NotNull @Min(0) Integer rank,
        @Size(max = 64) String scope,
        @Size(max = 128) String sourcePattern,
        @Size(max = 64) String severityPattern,
        Map<String, String> labelConditions,
        @NotNull IncidentPriority priorityMapping,
        @Min(1) Integer dedupWindowSeconds,
        UUID escalationPolicyId,
        Boolean active
) {
}
