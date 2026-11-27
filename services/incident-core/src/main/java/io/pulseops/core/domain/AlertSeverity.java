package io.pulseops.core.domain;

import com.fasterxml.jackson.annotation.JsonCreator;

import java.util.Locale;

/**
 * Canonical alert severity levels mapped to initial incident priority.
 */
public enum AlertSeverity {
    CRITICAL(IncidentPriority.P1),
    HIGH(IncidentPriority.P2),
    WARNING(IncidentPriority.P3),
    INFO(IncidentPriority.P4);

    private final IncidentPriority defaultPriority;

    AlertSeverity(IncidentPriority defaultPriority) {
        this.defaultPriority = defaultPriority;
    }

    public IncidentPriority toDefaultPriority() {
        return defaultPriority;
    }

    @JsonCreator
    public static AlertSeverity fromValue(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new IllegalArgumentException("Alert severity must not be blank");
        }
        return AlertSeverity.valueOf(raw.trim().toUpperCase(Locale.ROOT));
    }
}
