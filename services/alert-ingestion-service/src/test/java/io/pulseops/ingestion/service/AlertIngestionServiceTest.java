package io.pulseops.ingestion.service;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import io.pulseops.common.domain.AlertSeverity;
import io.pulseops.common.events.EventEnvelope;
import io.pulseops.common.events.KafkaTopics;
import io.pulseops.common.exception.DuplicateEventException;
import io.pulseops.common.outbox.OutboxEventWriter;
import io.pulseops.ingestion.api.dto.AlertIngestRequest;
import io.pulseops.ingestion.api.dto.AlertIngestResponse;
import io.pulseops.ingestion.domain.AlertEntity;
import io.pulseops.ingestion.repository.AlertRepository;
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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AlertIngestionServiceTest {

    @Mock
    private AlertRepository alertRepository;

    @Mock
    private FingerprintService fingerprintService;

    @Mock
    private OutboxEventWriter outboxEventWriter;

    private SimpleMeterRegistry meterRegistry;
    private AlertIngestionService service;
    private final Instant fixedNow = Instant.parse("2026-12-01T08:00:00Z");

    @BeforeEach
    void setUp() {
        meterRegistry = new SimpleMeterRegistry();
        service = new AlertIngestionService(
                alertRepository,
                fingerprintService,
                outboxEventWriter,
                meterRegistry,
                Clock.fixed(fixedNow, ZoneOffset.UTC)
        );
    }

    @Test
    @SuppressWarnings("unchecked")
    void ingestsAlertRecordsPrometheusCounterAndPropagatesTraceId() {
        AlertIngestRequest request = new AlertIngestRequest(
                "evt-101",
                fixedNow.minusSeconds(5),
                "Prometheus",
                "HighCpu",
                AlertSeverity.CRITICAL,
                Map.of("host", "api-01"),
                Map.of("cpu", 96)
        );
        String fingerprint = "a".repeat(64);
        String activeTraceId = "0123456789abcdef0123456789abcdef";

        when(alertRepository.existsByEventId("evt-101")).thenReturn(false);
        when(fingerprintService.computeFingerprint("Prometheus", "HighCpu", request.labels())).thenReturn(fingerprint);
        when(alertRepository.save(any(AlertEntity.class))).thenAnswer(inv -> inv.getArgument(0));
        when(outboxEventWriter.currentTraceIdOrFallback(anyString())).thenReturn(activeTraceId);

        AlertIngestResponse response = service.ingest(request);

        assertThat(response.status()).isEqualTo("ACCEPTED");
        assertThat(response.alertFingerprint()).isEqualTo(fingerprint);
        assertThat(meterRegistry.get("pulseops.alerts.ingested.total")
                .tag("source", "prometheus")
                .tag("severity", "CRITICAL")
                .counter()
                .count()).isEqualTo(1.0);

        ArgumentCaptor<EventEnvelope<?>> envelopeCaptor = ArgumentCaptor.forClass(EventEnvelope.class);
        verify(outboxEventWriter).enqueue(
                eq("Alert"),
                anyString(),
                eq("AlertReceivedEvent"),
                eq(KafkaTopics.ALERT_RAW),
                eq(fingerprint),
                envelopeCaptor.capture()
        );
        assertThat(envelopeCaptor.getValue().traceId()).isEqualTo(activeTraceId);
    }

    @Test
    void doesNotIncrementIngestedCounterOnDuplicateEvent() {
        AlertIngestRequest request = new AlertIngestRequest(
                "evt-dup",
                fixedNow,
                "prometheus",
                "DiskFull",
                AlertSeverity.HIGH,
                Map.of(),
                null
        );
        when(alertRepository.existsByEventId("evt-dup")).thenReturn(true);

        assertThatThrownBy(() -> service.ingest(request))
                .isInstanceOf(DuplicateEventException.class);

        verify(alertRepository, never()).save(any());
        assertThat(meterRegistry.find("pulseops.alerts.ingested.total").counter()).isNull();
    }
}
