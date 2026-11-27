package io.pulseops.core.api.dto;

import io.pulseops.core.domain.IncidentStatus;
import jakarta.validation.constraints.Size;

public record UpdateIncidentRequest(
        IncidentStatus status,

        @Size(max = 2000, message = "note must be at most 2000 characters")
        String note,

        @Size(max = 128, message = "actor must be at most 128 characters")
        String actor
) {
}
