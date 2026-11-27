package io.pulseops.incident.api.dto;

import io.pulseops.common.domain.AlertSeverity;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

public record CreateIncidentFromAlertRequest(
        @NotBlank String alertFingerprint,
        @NotBlank String source,
        @NotBlank String alertName,
        @NotNull AlertSeverity severity
) {
}
