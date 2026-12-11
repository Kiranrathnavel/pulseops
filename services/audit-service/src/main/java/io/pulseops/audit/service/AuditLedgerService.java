package io.pulseops.audit.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.pulseops.audit.api.dto.AuditEventResponse;
import io.pulseops.audit.domain.AuditEventEntity;
import io.pulseops.audit.repository.AuditEventRepository;
import jakarta.persistence.criteria.Predicate;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
@Slf4j
public class AuditLedgerService {

    private final AuditEventRepository auditRepository;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    @Autowired
    public AuditLedgerService(AuditEventRepository auditRepository, ObjectMapper objectMapper) {
        this(auditRepository, objectMapper, Clock.systemUTC());
    }

    AuditLedgerService(AuditEventRepository auditRepository, ObjectMapper objectMapper, Clock clock) {
        this.auditRepository = auditRepository;
        this.objectMapper = objectMapper;
        this.clock = clock;
    }

    @Transactional
    public void recordEvent(String topic, String rawJson) throws Exception {
        JsonNode root = objectMapper.readTree(rawJson);
        if (root == null || !root.isObject() || !root.hasNonNull("event_id") || !root.hasNonNull("event_type")) {
            log.warn("Ignoring malformed envelope on topic={}", topic);
            return;
        }

        String eventId = root.get("event_id").asText();
        if (auditRepository.existsByTopicAndEventId(topic, eventId)) {
            log.debug("Skipping duplicate audit record topic={} event_id={}", topic, eventId);
            return;
        }

        String schemaVersion = textOrDefault(root, "schema_version", "1.0");
        String eventType = root.get("event_type").asText();
        String traceId = nullableText(root, "trace_id");
        Instant now = Instant.now(clock);
        Instant occurredAt = parseInstant(root.get("occurred_at"), now);
        Instant producedAt = parseInstant(root.get("produced_at"), now);

        JsonNode payloadNode = root.get("payload");
        UUID incidentId = parseUuid(nullableText(payloadNode, "incident_id"));
        String alertFingerprint = nullableText(payloadNode, "alert_fingerprint");
        // Convert JsonNode deterministically into standard JDK collections to isolate persistence from SPI Jackson modules.
        Map<String, Object> envelopeMap = toJavaMap(root);

        try {
            auditRepository.save(AuditEventEntity.create(
                    eventId,
                    topic,
                    schemaVersion,
                    eventType,
                    traceId,
                    incidentId,
                    alertFingerprint,
                    occurredAt,
                    producedAt,
                    now,
                    envelopeMap
            ));
        } catch (DataIntegrityViolationException ex) {
            log.debug("Duplicate audit record ignored via DB constraint topic={} event_id={}", topic, eventId);
        }
    }

    @Transactional(readOnly = true)
    public Page<AuditEventResponse> listEvents(String topic, String eventType, UUID incidentId, Pageable pageable) {
        Specification<AuditEventEntity> spec = (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            if (topic != null && !topic.isBlank()) {
                predicates.add(cb.equal(root.get("topic"), topic.trim()));
            }
            if (eventType != null && !eventType.isBlank()) {
                predicates.add(cb.equal(root.get("eventType"), eventType.trim()));
            }
            if (incidentId != null) {
                predicates.add(cb.equal(root.get("incidentId"), incidentId));
            }
            return cb.and(predicates.toArray(new Predicate[0]));
        };
        return auditRepository.findAll(spec, pageable).map(this::toResponse);
    }

    @Transactional(readOnly = true)
    public List<AuditEventResponse> getIncidentTimeline(UUID incidentId) {
        List<String> traceIds = auditRepository.findDistinctTraceIdsByIncidentId(incidentId);
        List<AuditEventEntity> events = traceIds.isEmpty()
                ? auditRepository.findByIncidentIdOrderByOccurredAtAscRecordedAtAsc(incidentId)
                : auditRepository.findByIncidentIdOrTraceIdInOrderByOccurredAtAscRecordedAtAsc(incidentId, traceIds);
        return events.stream().map(this::toResponse).toList();
    }

    private String textOrDefault(JsonNode node, String field, String fallback) {
        String value = nullableText(node, field);
        return value != null ? value : fallback;
    }

    private String nullableText(JsonNode node, String field) {
        if (node == null || !node.hasNonNull(field)) {
            return null;
        }
        String text = node.get(field).asText();
        return (text == null || text.isBlank()) ? null : text.trim();
    }

    private Instant parseInstant(JsonNode node, Instant fallback) {
        if (node == null || node.isNull()) {
            return fallback;
        }
        try {
            return Instant.parse(node.asText());
        } catch (Exception ex) {
            return fallback;
        }
    }

    private UUID parseUuid(String raw) {
        if (raw == null) {
            return null;
        }
        try {
            return UUID.fromString(raw);
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }

    private Map<String, Object> toJavaMap(JsonNode node) {
        Map<String, Object> map = new LinkedHashMap<>();
        node.fields().forEachRemaining(entry -> map.put(entry.getKey(), toJavaValue(entry.getValue())));
        return map;
    }

    private Object toJavaValue(JsonNode node) {
        if (node == null || node.isNull()) {
            return null;
        }
        if (node.isObject()) {
            return toJavaMap(node);
        }
        if (node.isArray()) {
            List<Object> list = new ArrayList<>(node.size());
            node.forEach(item -> list.add(toJavaValue(item)));
            return list;
        }
        if (node.isBoolean()) {
            return node.booleanValue();
        }
        if (node.isNumber()) {
            return node.numberValue();
        }
        return node.asText();
    }

    private AuditEventResponse toResponse(AuditEventEntity entity) {
        return new AuditEventResponse(
                entity.getId(),
                entity.getEventId(),
                entity.getTopic(),
                entity.getSchemaVersion(),
                entity.getEventType(),
                entity.getTraceId(),
                entity.getIncidentId(),
                entity.getAlertFingerprint(),
                entity.getOccurredAt(),
                entity.getProducedAt(),
                entity.getRecordedAt(),
                entity.getPayload()
        );
    }
}
