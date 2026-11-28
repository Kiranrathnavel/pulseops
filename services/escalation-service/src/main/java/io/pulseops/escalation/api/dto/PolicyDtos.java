package io.pulseops.escalation.api.dto;

import io.pulseops.common.domain.IncidentPriority;
import io.pulseops.escalation.domain.EscalationJobStatus;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.UUID;

public final class PolicyDtos {

    private PolicyDtos() {
    }

    public record PolicyUpsertRequest(
            @NotBlank @Size(max = 150) String name,
            UUID teamId,
            @Min(1) Integer tier1WaitSeconds,
            @Min(1) Integer tier2WaitSeconds,
            UUID tier2UserId,
            UUID tier3UserId,
            Boolean isDefault,
            Boolean active
    ) {
    }

    public record PolicyResponse(
            UUID id,
            String name,
            UUID teamId,
            int tier1WaitSeconds,
            int tier2WaitSeconds,
            UUID tier2UserId,
            UUID tier3UserId,
            boolean isDefault,
            boolean active,
            Instant createdAt,
            Instant updatedAt
    ) {
    }

    public record EscalationJobResponse(
            UUID id,
            UUID incidentId,
            String incidentTitle,
            IncidentPriority priority,
            UUID policyId,
            int tier,
            Instant nextEscalationAt,
            EscalationJobStatus status,
            String leaseOwner,
            Instant leaseUntil,
            Instant lastTriggeredAt,
            Instant completedAt
    ) {
    }
}
