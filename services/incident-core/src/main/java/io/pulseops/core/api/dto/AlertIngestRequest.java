package io.pulseops.core.api.dto;

import io.pulseops.core.domain.AlertSeverity;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.Map;

/**
 * Canonical alert envelope accepted by POST /api/v1/alerts.
 */
public record AlertIngestRequest(
        @NotBlank(message = "event_id is required")
        @Size(max = 128, message = "event_id must be at most 128 characters")
        String eventId,

        @NotNull(message = "occurred_at is required")
        Instant occurredAt,

        @NotBlank(message = "source is required")
        @Size(max = 100, message = "source must be at most 100 characters")
        String source,

        @NotBlank(message = "alert_name is required")
        @Size(max = 200, message = "alert_name must be at most 200 characters")
        String alertName,

        @NotNull(message = "severity is required")
        AlertSeverity severity,

        Map<String, String> labels,

        Map<String, Object> payload
) {
}
