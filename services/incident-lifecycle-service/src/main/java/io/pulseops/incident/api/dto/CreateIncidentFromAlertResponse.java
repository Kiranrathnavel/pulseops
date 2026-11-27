package io.pulseops.incident.api.dto;

import io.pulseops.common.domain.IncidentPriority;
import io.pulseops.common.domain.IncidentStatus;

import java.util.UUID;

public record CreateIncidentFromAlertResponse(
        UUID incidentId,
        IncidentStatus incidentStatus,
        IncidentPriority priority
) {
}
