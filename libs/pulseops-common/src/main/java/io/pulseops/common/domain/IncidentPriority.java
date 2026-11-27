package io.pulseops.common.domain;

import com.fasterxml.jackson.annotation.JsonCreator;

import java.util.Locale;

public enum IncidentPriority {
    P1,
    P2,
    P3,
    P4;

    @JsonCreator
    public static IncidentPriority fromValue(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new IllegalArgumentException("Incident priority must not be blank");
        }
        return IncidentPriority.valueOf(raw.trim().toUpperCase(Locale.ROOT));
    }
}
