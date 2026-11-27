package io.pulseops.ingestion.api.dto;

import java.time.Instant;
import java.util.UUID;

public record ApiKeySummaryResponse(
        UUID id,
        String name,
        String keyPrefix,
        String roles,
        boolean active,
        String createdBy,
        Instant createdAt,
        Instant revokedAt
) {
}
