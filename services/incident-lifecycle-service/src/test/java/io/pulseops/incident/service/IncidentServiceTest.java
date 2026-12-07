package io.pulseops.incident.service;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import io.pulseops.common.domain.AlertSeverity;
import io.pulseops.common.domain.IncidentPriority;
import io.pulseops.common.domain.IncidentStatus;
import io.pulseops.common.events.AlertEvaluatedEvent;
import io.pulseops.common.events.EscalationTriggeredEvent;
import io.pulseops.common.events.IncidentStateChangedEvent;
import io.pulseops.common.events.KafkaTopics;
import io.pulseops.common.outbox.OutboxEventWriter;
import io.pulseops.incident.domain.IncidentEntity;
import io.pulseops.incident.repository.IncidentAnnotationRepository;
import io.pulseops.incident.repository.IncidentRepository;
import io.pulseops.incident.repository.ProcessedEventRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class IncidentServiceTest {

    @Mock
    private IncidentRepository incidentRepository;

    @Mock
    private IncidentAnnotationRepository annotationRepository;

    @Mock
    private ProcessedEventRepository processedEventRepository;

    @Mock
    private StringRedisTemplate stringRedisTemplate;

    @Mock
    private ValueOperations<String, String> valueOperations;

    @Mock
    private OutboxEventWriter outboxEventWriter;

    private SimpleMeterRegistry meterRegistry;
    private IncidentService incidentService;
    private final Instant fixedNow = Instant.parse("2026-11-28T12:00:00Z");

    @BeforeEach
    void setUp() {
        meterRegistry = new SimpleMeterRegistry();
        lenient().when(stringRedisTemplate.opsForValue()).thenReturn(valueOperations);
        incidentService = new IncidentService(
                incidentRepository,
                annotationRepository,
                processedEventRepository,
                stringRedisTemplate,
                outboxEventWriter,
                300,
                meterRegistry,
                Clock.fixed(fixedNow, ZoneOffset.UTC)
        );
    }

    @Test
    void suppressesDuplicateAlertStormUsingRedisSetnxKey() {
        String fingerprint = "f".repeat(64);
        long bucket = fixedNow.getEpochSecond() / 300;
        String expectedKey = "dedup:" + fingerprint + ":" + bucket;

        when(processedEventRepository.existsById("evt-2")).thenReturn(false);
        when(valueOperations.setIfAbsent(expectedKey, "1", Duration.ofSeconds(300))).thenReturn(false);

        AlertEvaluatedEvent evaluated = new AlertEvaluatedEvent(
                UUID.randomUUID(), "evt-2", fixedNow, fixedNow,
                "prometheus", "DiskFull", AlertSeverity.CRITICAL, fingerprint,
                Map.of(), UUID.randomUUID(), "crit-rule", IncidentPriority.P1, 300, null
        );

        incidentService.createIncidentFromEvaluatedAlert("evt-2", "trace-1", evaluated);

        verify(incidentRepository, never()).save(any());
        verify(outboxEventWriter, never()).enqueue(anyString(), anyString(), anyString(), eq(KafkaTopics.INCIDENT_CREATED), anyString(), any());
        verify(processedEventRepository).save(any());
        assertThat(meterRegistry.get("pulseops.alerts.deduplicated.total")
                .tag("source", "prometheus")
                .counter()
                .count()).isEqualTo(1.0);
    }

    @Test
    void opensNewIncidentOnUniqueAlertAndRecordsCreatedCounter() {
        String fingerprint = "b".repeat(64);
        long bucket = fixedNow.getEpochSecond() / 300;
        String expectedKey = "dedup:" + fingerprint + ":" + bucket;

        when(processedEventRepository.existsById("evt-open-1")).thenReturn(false);
        when(valueOperations.setIfAbsent(expectedKey, "1", Duration.ofSeconds(300))).thenReturn(true);
        when(incidentRepository.save(any(IncidentEntity.class))).thenAnswer(inv -> inv.getArgument(0));

        AlertEvaluatedEvent evaluated = new AlertEvaluatedEvent(
                UUID.randomUUID(), "evt-open-1", fixedNow, fixedNow,
                "prometheus", "DiskFull", AlertSeverity.CRITICAL, fingerprint,
                Map.of(), UUID.randomUUID(), "crit-rule", IncidentPriority.P1, 300, null
        );

        incidentService.createIncidentFromEvaluatedAlert("evt-open-1", "trace-open-1", evaluated);

        verify(incidentRepository).save(any(IncidentEntity.class));
        verify(outboxEventWriter).enqueue(anyString(), anyString(), anyString(), eq(KafkaTopics.INCIDENT_CREATED), anyString(), any());
        assertThat(meterRegistry.get("pulseops.incidents.created.total")
                .tag("priority", "P1")
                .counter()
                .count()).isEqualTo(1.0);
    }

    @Test
    void skipsEscalationIfIncidentAlreadyAcknowledged() {
        IncidentEntity incident = IncidentEntity.openFromAlert(
                "a".repeat(64), "prometheus", "Latency", IncidentPriority.P1, null, fixedNow);
        incident.transitionTo(IncidentStatus.ACKNOWLEDGED, "operator@pulseops.io", fixedNow);

        when(processedEventRepository.existsById("esc-1")).thenReturn(false);
        when(incidentRepository.findById(incident.getId())).thenReturn(Optional.of(incident));

        EscalationTriggeredEvent escalation = new EscalationTriggeredEvent(
                UUID.randomUUID(), incident.getId(), incident.getTitle(), IncidentPriority.P1,
                2, IncidentStatus.ESCALATED, UUID.randomUUID(), UUID.randomUUID(),
                "oncall2@pulseops.io", null, fixedNow
        );

        incidentService.applyEscalation("esc-1", "trace-2", escalation);

        assertThat(incident.getStatus()).isEqualTo(IncidentStatus.ACKNOWLEDGED);
        verify(incidentRepository, never()).save(any());
        verify(outboxEventWriter, never()).enqueue(anyString(), anyString(), anyString(), eq(KafkaTopics.INCIDENT_STATE_CHANGED), anyString(), any());
        verify(processedEventRepository).save(any());
    }

    @Test
    void autoClosesResolvedIncidentsPastCutoffAndEnqueuesOutboxEvent() {
        Instant oldResolvedTime = fixedNow.minus(Duration.ofHours(25));
        IncidentEntity resolved = IncidentEntity.openFromAlert(
                "c".repeat(64), "prometheus", "MemHigh", IncidentPriority.P2, null, oldResolvedTime.minusSeconds(60));
        resolved.transitionTo(IncidentStatus.RESOLVED, "resolver@pulseops.io", oldResolvedTime);

        when(incidentRepository.findByStatusAndResolvedAtBefore(
                IncidentStatus.RESOLVED, fixedNow.minus(Duration.ofHours(24))))
                .thenReturn(List.of(resolved));

        int count = incidentService.autoCloseResolvedIncidents(Duration.ofHours(24));

        assertThat(count).isEqualTo(1);
        assertThat(resolved.getStatus()).isEqualTo(IncidentStatus.CLOSED);
        assertThat(resolved.getClosedAt()).isEqualTo(fixedNow);
        verify(incidentRepository).save(resolved);
        verify(outboxEventWriter).enqueue(
                eq("Incident"),
                eq(resolved.getId().toString()),
                eq(IncidentStateChangedEvent.EVENT_TYPE),
                eq(KafkaTopics.INCIDENT_STATE_CHANGED),
                eq(resolved.getId().toString()),
                any()
        );
    }
}
