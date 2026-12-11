package io.pulseops.audit.api.dto;

import jakarta.validation.constraints.NotNull;

import java.time.Instant;

public record ReplayRequest(
        @NotNull(message = "start_time is required")
        Instant startTime,
        @NotNull(message = "end_time is required")
        Instant endTime,
        String sourceFilter,
        Boolean dryRun
) {
}
