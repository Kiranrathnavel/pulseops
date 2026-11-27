package io.pulseops.ingestion.api.dto;

import java.time.Instant;
import java.util.UUID;

public record CreateApiKeyResponse(
        UUID id,
        String name,
        String keyPrefix,
        String rawKey,
        String roles,
        Instant createdAt
) {
}
