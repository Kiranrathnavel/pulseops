package io.pulseops.audit.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import io.pulseops.audit.config.AuditJsonConfig;
import io.pulseops.audit.domain.AuditEventEntity;
import io.pulseops.audit.repository.AuditEventRepository;
import io.pulseops.common.domain.AlertSeverity;
import io.pulseops.common.events.AlertReceivedEvent;
import io.pulseops.common.events.EventEnvelope;
import org.hibernate.type.descriptor.java.JavaType;
import org.hibernate.type.format.FormatMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AuditLedgerServiceTest {

    @Mock
    private AuditEventRepository auditRepository;

    private AuditLedgerService service;

    @BeforeEach
    void setUp() {
        ObjectMapper mapper = new ObjectMapper()
                .registerModule(new JavaTimeModule())
                .setPropertyNamingStrategy(PropertyNamingStrategies.SNAKE_CASE);
        service = new AuditLedgerService(
                auditRepository,
                mapper,
                Clock.fixed(Instant.parse("2026-11-28T15:00:00Z"), ZoneOffset.UTC)
        );
    }

    @Test
    void persistsExtractedMetadataForNewEvent() throws Exception {
        UUID incidentId = UUID.randomUUID();
        String json = """
                {
                  "schema_version": "1.0",
                  "event_id": "evt-audit-1",
                  "event_type": "IncidentCreatedEvent",
                  "occurred_at": "2026-11-28T14:59:00Z",
                  "produced_at": "2026-11-28T14:59:01Z",
                  "trace_id": "trace-abc",
                  "payload": {
                    "incident_id": "%s",
                    "alert_fingerprint": "fp-xyz"
                  }
                }
                """.formatted(incidentId);

        when(auditRepository.existsByTopicAndEventId("incident.created", "evt-audit-1")).thenReturn(false);

        service.recordEvent("incident.created", json);

        ArgumentCaptor<AuditEventEntity> captor = ArgumentCaptor.forClass(AuditEventEntity.class);
        verify(auditRepository).save(captor.capture());
        AuditEventEntity saved = captor.getValue();
        assertThat(saved.getIncidentId()).isEqualTo(incidentId);
        assertThat(saved.getAlertFingerprint()).isEqualTo("fp-xyz");
        assertThat(saved.getTraceId()).isEqualTo("trace-abc");
        assertThat(saved.getEventType()).isEqualTo("IncidentCreatedEvent");
    }

    @Test
    void skipsDuplicateEventPerTopic() throws Exception {
        String json = """
                {
                  "schema_version": "1.0",
                  "event_id": "evt-audit-1",
                  "event_type": "IncidentCreatedEvent"
                }
                """;
        when(auditRepository.existsByTopicAndEventId("incident.created", "evt-audit-1")).thenReturn(true);

        service.recordEvent("incident.created", json);

        verify(auditRepository, never()).save(any(AuditEventEntity.class));
    }

    @Test
    @SuppressWarnings("unchecked")
    void preservesNestedSourceInStoredEnvelopePayload() throws Exception {
        ObjectMapper mapper = new ObjectMapper()
                .findAndRegisterModules()
                .setPropertyNamingStrategy(PropertyNamingStrategies.SNAKE_CASE);
        mapper.configure(com.fasterxml.jackson.databind.SerializationFeature.WRITE_DATES_AS_TIMESTAMPS, false);
        AuditLedgerService scalaAwareService = new AuditLedgerService(
                auditRepository,
                mapper,
                Clock.fixed(Instant.parse("2026-11-28T15:00:00Z"), ZoneOffset.UTC)
        );
        Instant t0 = Instant.parse("2026-11-29T12:00:10Z");
        String json = mapper.writeValueAsString(EventEnvelope.of(
                "replay-prom-1",
                AlertReceivedEvent.EVENT_TYPE,
                t0,
                t0,
                "trace-replay-prom",
                new AlertReceivedEvent(UUID.randomUUID(), "replay-prom-1", t0, t0, "prometheus",
                        "HighCpu", AlertSeverity.CRITICAL, "p".repeat(64), Map.of(), Map.of())
        ));
        when(auditRepository.existsByTopicAndEventId("alert.raw", "replay-prom-1")).thenReturn(false);

        scalaAwareService.recordEvent("alert.raw", json);

        ArgumentCaptor<AuditEventEntity> captor = ArgumentCaptor.forClass(AuditEventEntity.class);
        verify(auditRepository).save(captor.capture());
        AuditEventEntity saved = captor.getValue();
        assertThat(saved.getOccurredAt()).isEqualTo(t0);
        Map<String, Object> innerPayload = (Map<String, Object>) saved.getPayload().get("payload");
        assertThat(innerPayload).containsEntry("source", "prometheus");
        String roundTripped = mapper.writeValueAsString(saved.getPayload());
        assertThat(roundTripped).contains("\"source\":\"prometheus\"");
        assertThat(roundTripped).doesNotContain("traversable_again");

        FormatMapper safeMapper = AuditJsonConfig.createSafeFormatMapper(mapper);
        @SuppressWarnings({"unchecked", "rawtypes"})
        JavaType<Map<String, Object>> mapJavaType = org.mockito.Mockito.mock(JavaType.class);
        when((Class) mapJavaType.getJavaTypeClass()).thenReturn(Map.class);
        String hibernateJson = safeMapper.toString(saved.getPayload(), mapJavaType, null);
        Map<String, Object> reloaded = safeMapper.fromString(hibernateJson, mapJavaType, null);
        @SuppressWarnings("unchecked")
        Map<String, Object> reloadedInner = (Map<String, Object>) reloaded.get("payload");
        assertThat(reloadedInner).isInstanceOf(java.util.LinkedHashMap.class);
        assertThat(reloadedInner).containsEntry("source", "prometheus");
    }
}
