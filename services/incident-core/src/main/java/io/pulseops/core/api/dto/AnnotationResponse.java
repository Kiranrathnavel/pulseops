package io.pulseops.core.api.dto;

import java.time.Instant;
import java.util.UUID;

public record AnnotationResponse(
        UUID id,
        String author,
        String note,
        Instant createdAt
) {
}
