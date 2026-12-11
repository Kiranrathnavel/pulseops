package io.pulseops.audit.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.pulseops.audit.api.dto.ReplayRequest;
import io.pulseops.audit.api.dto.ReplayResponse;
import io.pulseops.audit.domain.AuditEventEntity;
import io.pulseops.audit.repository.AuditEventRepository;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.header.internals.RecordHeader;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

@Service
@Slf4j
public class ReplayService {

    public static final String REPLAY_TOPIC_PREFIX = "replay.";
    public static final String HEADER_REPLAY = "X-PulseOps-Replay";
    public static final String HEADER_REPLAY_ID = "X-PulseOps-Replay-Id";
    public static final String HEADER_ORIGINAL_TOPIC = "X-PulseOps-Original-Topic";
    public static final String HEADER_NOTIFICATION_SIDE_EFFECTS = "X-PulseOps-Notification-Side-Effects";
    private static final int PAGE_BATCH_SIZE = 250;
    private static final long SEND_TIMEOUT_MS = 5000L;

    private final AuditEventRepository auditRepository;
    private final KafkaTemplate<String, String> kafkaTemplate;
    private final ObjectMapper objectMapper;
    private final TransactionTemplate readOnlyTransactionTemplate;
    private final boolean replayEnabled;
    private final boolean notificationSideEffectsEnabled;
    private final int maxEventsPerRequest;

    @Autowired
    public ReplayService(
            AuditEventRepository auditRepository,
            @Qualifier("outboxStringKafkaTemplate") KafkaTemplate<String, String> kafkaTemplate,
            ObjectMapper objectMapper,
            PlatformTransactionManager transactionManager,
            @Value("${pulseops.replay.enabled:true}") boolean replayEnabled,
            @Value("${pulseops.replay.notification-side-effects-enabled:false}") boolean notificationSideEffectsEnabled,
            @Value("${pulseops.replay.max-events-per-request:1000}") int maxEventsPerRequest) {
        this.auditRepository = auditRepository;
        this.kafkaTemplate = kafkaTemplate;
        this.objectMapper = objectMapper;
        this.readOnlyTransactionTemplate = buildReadOnlyTransactionTemplate(transactionManager);
        this.replayEnabled = replayEnabled;
        this.notificationSideEffectsEnabled = notificationSideEffectsEnabled;
        this.maxEventsPerRequest = Math.max(1, maxEventsPerRequest);
    }

    ReplayService(
            AuditEventRepository auditRepository,
            KafkaTemplate<String, String> kafkaTemplate,
            ObjectMapper objectMapper,
            boolean replayEnabled,
            boolean notificationSideEffectsEnabled,
            int maxEventsPerRequest) {
        this(auditRepository, kafkaTemplate, objectMapper, null, replayEnabled, notificationSideEffectsEnabled, maxEventsPerRequest);
    }

    private static TransactionTemplate buildReadOnlyTransactionTemplate(PlatformTransactionManager transactionManager) {
        if (transactionManager == null) {
            return null;
        }
        TransactionTemplate template = new TransactionTemplate(transactionManager);
        template.setReadOnly(true);
        template.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRED);
        return template;
    }

    /**
     * Replays recorded domain events within a time window to isolated {@code replay.<topic>} destinations.
     * Production notification side effects are explicitly disabled to prevent duplicate paging or Slack alerts.
     */
    public ReplayResponse replayEvents(ReplayRequest request, String actor) {
        validateConfiguration();
        validateWindow(request.startTime(), request.endTime());

        String normalizedFilter = normalizeBlankToNull(request.sourceFilter());
        boolean dryRun = Boolean.TRUE.equals(request.dryRun());
        UUID replayId = UUID.randomUUID();

        // Keep database transaction strictly scoped to loading events before blocking on Kafka sends.
        List<AuditEventEntity> matched = readOnlyTransactionTemplate != null
                ? readOnlyTransactionTemplate.execute(status ->
                        collectMatchedEvents(request.startTime(), request.endTime(), normalizedFilter))
                : collectMatchedEvents(request.startTime(), request.endTime(), normalizedFilter);

        if (matched == null) {
            matched = List.of();
        }

        Map<String, Integer> eventsByTopic = new LinkedHashMap<>();
        Set<String> replayTopics = new LinkedHashSet<>();
        int publishedCount = 0;

        for (AuditEventEntity entity : matched) {
            String replayTopic = REPLAY_TOPIC_PREFIX + entity.getTopic();
            eventsByTopic.merge(replayTopic, 1, Integer::sum);
            replayTopics.add(replayTopic);

            if (!dryRun) {
                publishReplayRecord(replayId, replayTopic, entity);
                publishedCount++;
            }
        }

        log.info(
                "Completed audit replay replay_id={} actor={} dry_run={} start_time={} end_time={} source_filter={} matched_events={} published_events={} topics={}",
                replayId,
                actor,
                dryRun,
                request.startTime(),
                request.endTime(),
                normalizedFilter,
                matched.size(),
                publishedCount,
                replayTopics
        );

        return new ReplayResponse(
                replayId,
                request.startTime(),
                request.endTime(),
                normalizedFilter,
                matched.size(),
                publishedCount,
                true,
                dryRun,
                eventsByTopic,
                List.copyOf(replayTopics)
        );
    }

    private void validateConfiguration() {
        if (!replayEnabled) {
            throw new IllegalArgumentException("Safe replay is currently disabled by configuration");
        }
        // Fail closed if unsafe live notification side effects are ever toggled on in config.
        if (notificationSideEffectsEnabled) {
            throw new IllegalArgumentException(
                    "Replay notification side effects must remain disabled for safe replay execution");
        }
    }

    private void validateWindow(Instant startTime, Instant endTime) {
        if (startTime.isAfter(endTime)) {
            throw new IllegalArgumentException("start_time must be before or equal to end_time");
        }
        if (Duration.between(startTime, endTime).toDays() > 31) {
            throw new IllegalArgumentException("Replay time window cannot exceed 31 days per request");
        }
    }

    private List<AuditEventEntity> collectMatchedEvents(Instant startTime, Instant endTime, String sourceFilter) {
        List<AuditEventEntity> matched = new ArrayList<>();
        int page = 0;
        int maxScannedPages = Math.max(20, (maxEventsPerRequest * 10) / PAGE_BATCH_SIZE);

        Sort chronologicalSort = Sort.by(Sort.Order.asc("occurredAt"), Sort.Order.asc("recordedAt"));

        while (page < maxScannedPages) {
            List<AuditEventEntity> slice = auditRepository.findWindowForReplay(
                    startTime,
                    endTime,
                    PageRequest.of(page, PAGE_BATCH_SIZE, chronologicalSort)
            );
            if (slice.isEmpty()) {
                break;
            }
            for (AuditEventEntity entity : slice) {
                if (isReplayableTopic(entity.getTopic()) && matchesSourceFilter(entity, sourceFilter)) {
                    matched.add(entity);
                    if (matched.size() > maxEventsPerRequest) {
                        throw new IllegalArgumentException(
                                "Matched events exceed pulseops.replay.max-events-per-request limit of "
                                        + maxEventsPerRequest + "; narrow time window or source_filter");
                    }
                }
            }
            if (slice.size() < PAGE_BATCH_SIZE) {
                break;
            }
            page++;
        }
        return matched;
    }

    private boolean isReplayableTopic(String topic) {
        return topic != null && !topic.isBlank() && !topic.startsWith(REPLAY_TOPIC_PREFIX);
    }

    private boolean matchesSourceFilter(AuditEventEntity entity, String sourceFilter) {
        if (sourceFilter == null) {
            return true;
        }
        String eventSource = extractSource(entity.getPayload());
        return eventSource != null && eventSource.equalsIgnoreCase(sourceFilter.toLowerCase(Locale.ROOT));
    }

    private String extractSource(Map<String, Object> envelope) {
        if (envelope == null) {
            return null;
        }
        Object nested = envelope.get("payload");
        if (nested instanceof Map<?, ?> payloadMap) {
            Object source = payloadMap.get("source");
            if (source != null) {
                return source.toString();
            }
        }
        Object topLevelSource = envelope.get("source");
        return topLevelSource == null ? null : topLevelSource.toString();
    }

    private void publishReplayRecord(UUID replayId, String replayTopic, AuditEventEntity entity) {
        try {
            String key = resolveRecordKey(entity);
            String body = objectMapper.writeValueAsString(entity.getPayload());
            ProducerRecord<String, String> record = new ProducerRecord<>(replayTopic, key, body);
            record.headers()
                    .add(new RecordHeader(HEADER_REPLAY, "true".getBytes(StandardCharsets.UTF_8)))
                    .add(new RecordHeader(HEADER_REPLAY_ID, replayId.toString().getBytes(StandardCharsets.UTF_8)))
                    .add(new RecordHeader(HEADER_ORIGINAL_TOPIC, entity.getTopic().getBytes(StandardCharsets.UTF_8)))
                    .add(new RecordHeader(HEADER_NOTIFICATION_SIDE_EFFECTS, "disabled".getBytes(StandardCharsets.UTF_8)));

            kafkaTemplate.send(record).get(SEND_TIMEOUT_MS, TimeUnit.MILLISECONDS);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while publishing replay event " + entity.getEventId(), ex);
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to publish replay event " + entity.getEventId()
                    + " to topic " + replayTopic, ex);
        }
    }

    private String resolveRecordKey(AuditEventEntity entity) {
        if (entity.getIncidentId() != null) {
            return entity.getIncidentId().toString();
        }
        if (entity.getAlertFingerprint() != null && !entity.getAlertFingerprint().isBlank()) {
            return entity.getAlertFingerprint();
        }
        return entity.getEventId();
    }

    private String normalizeBlankToNull(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value.trim();
    }
}
