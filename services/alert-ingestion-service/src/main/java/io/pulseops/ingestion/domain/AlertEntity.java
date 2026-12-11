package io.pulseops.ingestion.domain;

import io.pulseops.common.domain.AlertSeverity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

@Entity
@Table(name = "alerts")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class AlertEntity {

    @Id
    private UUID id;

    @Column(name = "event_id", nullable = false, unique = true, length = 128)
    private String eventId;

    @Column(name = "occurred_at", nullable = false)
    private Instant occurredAt;

    @Column(name = "received_at", nullable = false)
    private Instant receivedAt;

    @Column(name = "source", nullable = false, length = 100)
    private String source;

    @Column(name = "alert_name", nullable = false, length = 200)
    private String alertName;

    @Enumerated(EnumType.STRING)
    @Column(name = "severity", nullable = false, length = 20)
    private AlertSeverity severity;

    @Column(name = "alert_fingerprint", nullable = false, length = 64)
    private String alertFingerprint;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "labels", nullable = false, columnDefinition = "jsonb")
    private Map<String, String> labels;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "payload", columnDefinition = "jsonb")
    private Map<String, Object> payload;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "raw_envelope", nullable = false, columnDefinition = "jsonb")
    private Map<String, Object> rawEnvelope;

    @Column(name = "incident_id")
    private UUID incidentId;

    public static AlertEntity create(
            String eventId,
            Instant occurredAt,
            Instant receivedAt,
            String source,
            String alertName,
            AlertSeverity severity,
            String alertFingerprint,
            Map<String, String> labels,
            Map<String, Object> payload,
            Map<String, Object> rawEnvelope,
            UUID incidentId) {
        AlertEntity entity = new AlertEntity();
        entity.id = UUID.randomUUID();
        entity.eventId = eventId;
        entity.occurredAt = occurredAt;
        entity.receivedAt = receivedAt;
        entity.source = source;
        entity.alertName = alertName;
        entity.severity = severity;
        entity.alertFingerprint = alertFingerprint;
        entity.labels = safeImmutableMap(labels);
        entity.payload = payload;
        entity.rawEnvelope = rawEnvelope;
        entity.incidentId = incidentId;
        return entity;
    }

    private static Map<String, String> safeImmutableMap(Map<String, String> source) {
        if (source == null || source.isEmpty()) {
            return Map.of();
        }
        Map<String, String> copy = new LinkedHashMap<>();
        source.forEach((key, value) -> {
            if (key != null && value != null) {
                copy.put(key, value);
            }
        });
        return Collections.unmodifiableMap(copy);
    }
}
