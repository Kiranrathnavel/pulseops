package io.pulseops.audit.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

@Entity
@Table(name = "audit_events")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class AuditEventEntity {

    @Id
    private UUID id;

    @Column(name = "event_id", nullable = false, length = 128)
    private String eventId;

    @Column(name = "topic", nullable = false, length = 128)
    private String topic;

    @Column(name = "schema_version", nullable = false, length = 16)
    private String schemaVersion;

    @Column(name = "event_type", nullable = false, length = 64)
    private String eventType;

    @Column(name = "trace_id", length = 128)
    private String traceId;

    @Column(name = "incident_id")
    private UUID incidentId;

    @Column(name = "alert_fingerprint", length = 64)
    private String alertFingerprint;

    @Column(name = "occurred_at", nullable = false)
    private Instant occurredAt;

    @Column(name = "produced_at", nullable = false)
    private Instant producedAt;

    @Column(name = "recorded_at", nullable = false)
    private Instant recordedAt;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "payload", nullable = false, columnDefinition = "jsonb")
    private Map<String, Object> payload;

    public static AuditEventEntity create(
            String eventId,
            String topic,
            String schemaVersion,
            String eventType,
            String traceId,
            UUID incidentId,
            String alertFingerprint,
            Instant occurredAt,
            Instant producedAt,
            Instant recordedAt,
            Map<String, Object> payload) {
        AuditEventEntity entity = new AuditEventEntity();
        entity.id = UUID.randomUUID();
        entity.eventId = eventId;
        entity.topic = topic;
        entity.schemaVersion = schemaVersion;
        entity.eventType = eventType;
        entity.traceId = traceId;
        entity.incidentId = incidentId;
        entity.alertFingerprint = alertFingerprint;
        entity.occurredAt = occurredAt;
        entity.producedAt = producedAt;
        entity.recordedAt = recordedAt;
        entity.payload = payload == null ? Map.of() : payload;
        return entity;
    }
}
