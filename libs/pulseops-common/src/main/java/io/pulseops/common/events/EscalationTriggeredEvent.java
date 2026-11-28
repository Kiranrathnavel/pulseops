package io.pulseops.common.events;

import io.pulseops.common.domain.IncidentPriority;
import io.pulseops.common.domain.IncidentStatus;

import java.time.Instant;
import java.util.UUID;

public record EscalationTriggeredEvent(
        UUID escalationJobId,
        UUID incidentId,
        String incidentTitle,
        IncidentPriority priority,
        int tier,
        IncidentStatus targetStatus,
        UUID policyId,
        UUID targetTeamId,
        String targetRecipientEmail,
        String slackWebhookUrl,
        Instant triggeredAt
) {
    public static final String EVENT_TYPE = "EscalationTriggeredEvent";
}
