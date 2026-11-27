package io.pulseops.incident.api.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record AddAnnotationRequest(
        @NotBlank(message = "note is required")
        @Size(max = 2000, message = "note must be at most 2000 characters")
        String note,

        @Size(max = 128, message = "actor must be at most 128 characters")
        String actor
) {
}
