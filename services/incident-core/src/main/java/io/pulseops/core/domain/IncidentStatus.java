package io.pulseops.core.domain;

import com.fasterxml.jackson.annotation.JsonCreator;

import java.util.EnumSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Incident lifecycle state machine aligned with the PulseOps specification.
 */
public enum IncidentStatus {
    FIRING,
    ACKNOWLEDGED,
    ESCALATED,
    CRITICAL,
    RESOLVED,
    CLOSED;

    private static final Map<IncidentStatus, Set<IncidentStatus>> ALLOWED_TRANSITIONS = Map.of(
        FIRING, EnumSet.of(ACKNOWLEDGED, ESCALATED, RESOLVED),
        ESCALATED, EnumSet.of(ACKNOWLEDGED, CRITICAL, RESOLVED),
        CRITICAL, EnumSet.of(ACKNOWLEDGED, RESOLVED),
        ACKNOWLEDGED, EnumSet.of(RESOLVED),
        RESOLVED, EnumSet.of(CLOSED),
        CLOSED, EnumSet.noneOf(IncidentStatus.class)
    );

    public boolean canTransitionTo(IncidentStatus target) {
        return target != null && ALLOWED_TRANSITIONS.getOrDefault(this, EnumSet.noneOf(IncidentStatus.class)).contains(target);
    }

    @JsonCreator
    public static IncidentStatus fromValue(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new IllegalArgumentException("Incident status must not be blank");
        }
        return IncidentStatus.valueOf(raw.trim().toUpperCase(Locale.ROOT));
    }
}
