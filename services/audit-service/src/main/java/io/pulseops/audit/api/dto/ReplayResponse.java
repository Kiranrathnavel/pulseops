package io.pulseops.audit.api.dto;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public record ReplayResponse(
        UUID replayId,
        Instant startTime,
        Instant endTime,
        String sourceFilter,
        int matchedEvents,
        int publishedEvents,
        boolean notificationDispatchDisabled,
        boolean dryRun,
        Map<String, Integer> eventsByTopic,
        List<String> replayTopics
) {
}
