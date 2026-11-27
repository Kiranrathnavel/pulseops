package io.pulseops.common.events;

import io.pulseops.common.domain.AlertSeverity;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

public record AlertReceivedEvent(
        UUID alertId,
        String eventId,
        Instant occurredAt,
        Instant receivedAt,
        String source,
        String alertName,
        AlertSeverity severity,
        String alertFingerprint,
        Map<String, String> labels,
        Map<String, Object> rawPayload
) {
    public static final String EVENT_TYPE = "AlertReceivedEvent";
}
