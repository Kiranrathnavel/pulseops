package io.pulseops.audit.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.pulseops.audit.api.dto.ReplayRequest;
import io.pulseops.audit.api.dto.ReplayResponse;
import io.pulseops.audit.domain.AuditEventEntity;
import io.pulseops.audit.repository.AuditEventRepository;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ReplayServiceTest {

    @Mock
    private AuditEventRepository auditRepository;

    @Mock
    private KafkaTemplate<String, String> kafkaTemplate;

    private ObjectMapper objectMapper;
    private ReplayService replayService;

    @BeforeEach
    void setUp() {
        objectMapper = new ObjectMapper().findAndRegisterModules();
        replayService = new ReplayService(auditRepository, kafkaTemplate, objectMapper, true, false, 100);
    }

    @Test
    void dryRunCountsMatchedEventsWithoutPublishingToKafka() {
        Instant t0 = Instant.parse("2026-12-01T10:00:00Z");
        UUID incidentId = UUID.randomUUID();
        AuditEventEntity promEvent = AuditEventEntity.create(
                "evt-1", "alert.raw", "1.0", "AlertReceivedEvent", "trace-1", incidentId, "fp-1",
                t0.plusSeconds(10), t0.plusSeconds(10), t0.plusSeconds(11),
                Map.of("event_id", "evt-1", "payload", Map.of("source", "prometheus"))
        );
        AuditEventEntity datadogEvent = AuditEventEntity.create(
                "evt-2", "alert.raw", "1.0", "AlertReceivedEvent", "trace-2", null, "fp-2",
                t0.plusSeconds(20), t0.plusSeconds(20), t0.plusSeconds(21),
                Map.of("event_id", "evt-2", "payload", Map.of("source", "datadog"))
        );

        when(auditRepository.findByOccurredAtGreaterThanEqualAndOccurredAtLessThanEqualOrderByOccurredAtAscRecordedAtAsc(
                any(), any(), any()))
                .thenReturn(List.of(promEvent, datadogEvent));

        ReplayResponse response = replayService.replayEvents(
                new ReplayRequest(t0, t0.plusSeconds(60), "prometheus", true),
                "admin@pulseops.io"
        );

        assertThat(response.matchedEvents()).isEqualTo(1);
        assertThat(response.publishedEvents()).isEqualTo(0);
        assertThat(response.dryRun()).isTrue();
        assertThat(response.notificationDispatchDisabled()).isTrue();
        assertThat(response.eventsByTopic()).containsEntry("replay.alert.raw", 1);
        assertThat(response.replayTopics()).containsExactly("replay.alert.raw");
        verifyNoInteractions(kafkaTemplate);
    }

    @Test
    @SuppressWarnings("unchecked")
    void publishesOnlyToIsolatedReplayTopicsWithSideEffectsDisabledHeader() {
        Instant t0 = Instant.parse("2026-12-01T10:00:00Z");
        UUID incidentId = UUID.randomUUID();
        AuditEventEntity alertEvent = AuditEventEntity.create(
                "evt-1", "incident.created", "1.0", "IncidentCreatedEvent", "trace-1", incidentId, "fp-1",
                t0.plusSeconds(5), t0.plusSeconds(5), t0.plusSeconds(6),
                Map.of("event_id", "evt-1", "payload", Map.of("source", "prometheus", "incident_id", incidentId.toString()))
        );
        AuditEventEntity alreadyReplayTopic = AuditEventEntity.create(
                "evt-r", "replay.alert.raw", "1.0", "AlertReceivedEvent", "trace-r", null, "fp-r",
                t0.plusSeconds(6), t0.plusSeconds(6), t0.plusSeconds(7),
                Map.of("event_id", "evt-r", "payload", Map.of("source", "prometheus"))
        );

        when(auditRepository.findByOccurredAtGreaterThanEqualAndOccurredAtLessThanEqualOrderByOccurredAtAscRecordedAtAsc(
                any(), any(), any()))
                .thenReturn(List.of(alertEvent, alreadyReplayTopic));
        when(kafkaTemplate.send(any(ProducerRecord.class)))
                .thenReturn(CompletableFuture.completedFuture((SendResult<String, String>) null));

        ReplayResponse response = replayService.replayEvents(
                new ReplayRequest(t0, t0.plusSeconds(60), null, false),
                "admin@pulseops.io"
        );

        assertThat(response.matchedEvents()).isEqualTo(1);
        assertThat(response.publishedEvents()).isEqualTo(1);
        assertThat(response.dryRun()).isFalse();
        assertThat(response.replayTopics()).containsExactly("replay.incident.created");

        ArgumentCaptor<ProducerRecord<String, String>> captor = ArgumentCaptor.forClass(ProducerRecord.class);
        verify(kafkaTemplate).send(captor.capture());
        ProducerRecord<String, String> sent = captor.getValue();
        assertThat(sent.topic()).isEqualTo("replay.incident.created");
        assertThat(sent.key()).isEqualTo(incidentId.toString());
        assertThat(new String(sent.headers().lastHeader(ReplayService.HEADER_REPLAY).value(), StandardCharsets.UTF_8))
                .isEqualTo("true");
        assertThat(new String(
                sent.headers().lastHeader(ReplayService.HEADER_NOTIFICATION_SIDE_EFFECTS).value(),
                StandardCharsets.UTF_8))
                .isEqualTo("disabled");
    }

    @Test
    void rejectsInvertedTimeWindowAndUnsafeNotificationConfiguration() {
        Instant t0 = Instant.parse("2026-12-01T10:00:00Z");
        assertThatThrownBy(() -> replayService.replayEvents(
                new ReplayRequest(t0.plusSeconds(60), t0, null, true), "admin@pulseops.io"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("start_time");

        ReplayService unsafeService = new ReplayService(auditRepository, kafkaTemplate, objectMapper, true, true, 100);
        assertThatThrownBy(() -> unsafeService.replayEvents(
                new ReplayRequest(t0, t0.plusSeconds(10), null, false), "admin@pulseops.io"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("side effects");
    }
}
