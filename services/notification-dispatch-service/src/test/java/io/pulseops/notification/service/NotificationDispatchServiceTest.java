package io.pulseops.notification.service;

import io.github.resilience4j.bulkhead.BulkheadConfig;
import io.github.resilience4j.bulkhead.BulkheadRegistry;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import io.pulseops.common.domain.IncidentPriority;
import io.pulseops.common.domain.IncidentStatus;
import io.pulseops.common.events.EscalationTriggeredEvent;
import io.pulseops.common.events.IncidentCreatedEvent;
import io.pulseops.common.events.KafkaTopics;
import io.pulseops.common.outbox.OutboxEventWriter;
import io.pulseops.notification.domain.NotificationAttemptEntity;
import io.pulseops.notification.domain.NotificationChannel;
import io.pulseops.notification.domain.NotificationEntity;
import io.pulseops.notification.repository.NotificationAttemptRepository;
import io.pulseops.notification.repository.NotificationRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mail.MailSendException;
import org.springframework.retry.support.RetryTemplate;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class NotificationDispatchServiceTest {

    @Mock
    private NotificationRepository notificationRepository;

    @Mock
    private NotificationAttemptRepository attemptRepository;

    @Mock
    private NotificationChannelSender emailSender;

    @Mock
    private NotificationChannelSender slackSender;

    @Mock
    private OutboxEventWriter outboxEventWriter;

    @Mock
    private TransactionTemplate transactionTemplate;

    private SimpleMeterRegistry meterRegistry;
    private BulkheadRegistry bulkheadRegistry;
    private CircuitBreakerRegistry circuitBreakerRegistry;
    private NotificationDispatchService service;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        meterRegistry = new SimpleMeterRegistry();
        bulkheadRegistry = BulkheadRegistry.of(BulkheadConfig.custom()
                .maxConcurrentCalls(1)
                .maxWaitDuration(Duration.ZERO)
                .build());
        circuitBreakerRegistry = CircuitBreakerRegistry.of(CircuitBreakerConfig.custom()
                .slidingWindowSize(3)
                .minimumNumberOfCalls(3)
                .failureRateThreshold(50.0f)
                .waitDurationInOpenState(Duration.ofSeconds(15))
                .build());
        when(emailSender.channel()).thenReturn(NotificationChannel.EMAIL);
        org.mockito.Mockito.lenient().when(slackSender.channel()).thenReturn(NotificationChannel.SLACK);
        doAnswer(inv -> {
            Consumer<TransactionStatus> cb = inv.getArgument(0);
            cb.accept(mock(TransactionStatus.class));
            return null;
        }).when(transactionTemplate).executeWithoutResult(any());

        RetryTemplate fastRetry = RetryTemplate.builder()
                .maxAttempts(3)
                .fixedBackoff(1L)
                .retryOn(Exception.class)
                .build();
        service = new NotificationDispatchService(
                notificationRepository,
                attemptRepository,
                List.of(emailSender, slackSender),
                fastRetry,
                outboxEventWriter,
                transactionTemplate,
                "oncall@pulseops.local",
                "",
                bulkheadRegistry,
                circuitBreakerRegistry,
                meterRegistry,
                Clock.fixed(Instant.parse("2026-11-28T12:00:00Z"), ZoneOffset.UTC)
        );
    }

    @Test
    void routesToDlqAfterThreeFailedAttempts() {
        when(notificationRepository.existsBySourceEventIdAndRecipientAndChannel(
                "evt-fail-1", "oncall@pulseops.local", NotificationChannel.EMAIL)).thenReturn(false);
        when(notificationRepository.save(any(NotificationEntity.class))).thenAnswer(inv -> inv.getArgument(0));
        when(attemptRepository.save(any(NotificationAttemptEntity.class))).thenAnswer(inv -> inv.getArgument(0));
        doThrow(new MailSendException("SMTP offline")).when(emailSender).send(anyString(), anyString(), anyString());

        IncidentCreatedEvent event = new IncidentCreatedEvent(
                UUID.randomUUID(), "alert-1", "fp-1", "[prometheus] DbDown",
                "prometheus", "DbDown", IncidentPriority.P1, IncidentStatus.FIRING,
                null, Instant.now(), Instant.now()
        );

        service.handleIncidentCreated("evt-fail-1", "trace-1", event);

        verify(emailSender, times(3)).send(eq("oncall@pulseops.local"), anyString(), anyString());
        verify(attemptRepository, times(3)).save(any());
        verify(outboxEventWriter).enqueue(any(), any(), any(), eq(KafkaTopics.NOTIFICATION_FAILED_DLQ), anyString(), any());
        verify(outboxEventWriter, never()).enqueue(any(), any(), any(), eq(KafkaTopics.NOTIFICATION_DISPATCHED), anyString(), any());
        assertThat(meterRegistry.get("pulseops.notifications.dispatched.total")
                .tag("channel", "EMAIL")
                .tag("status", "FAILED_DLQ")
                .counter()
                .count()).isEqualTo(1.0);
    }

    @Test
    void retriesTransientFailureAndPublishesDispatchedEventOnRecovery() {
        when(notificationRepository.existsBySourceEventIdAndRecipientAndChannel(
                "evt-recover-1", "oncall@pulseops.local", NotificationChannel.EMAIL)).thenReturn(false);
        when(notificationRepository.save(any(NotificationEntity.class))).thenAnswer(inv -> inv.getArgument(0));
        when(attemptRepository.save(any(NotificationAttemptEntity.class))).thenAnswer(inv -> inv.getArgument(0));
        doThrow(new MailSendException("Temporary glitch"))
                .doNothing()
                .when(emailSender).send(anyString(), anyString(), anyString());

        IncidentCreatedEvent event = new IncidentCreatedEvent(
                UUID.randomUUID(), "alert-2", "fp-2", "[prometheus] CpuHigh",
                "prometheus", "CpuHigh", IncidentPriority.P2, IncidentStatus.FIRING,
                null, Instant.now(), Instant.now()
        );

        service.handleIncidentCreated("evt-recover-1", "trace-2", event);

        verify(emailSender, times(2)).send(eq("oncall@pulseops.local"), anyString(), anyString());
        verify(attemptRepository, times(2)).save(any());
        verify(outboxEventWriter).enqueue(any(), any(), any(), eq(KafkaTopics.NOTIFICATION_DISPATCHED), anyString(), any());
        assertThat(meterRegistry.get("pulseops.notifications.dispatched.total")
                .tag("channel", "EMAIL")
                .tag("status", "SENT")
                .counter()
                .count()).isEqualTo(1.0);
    }

    @Test
    void isolatesSaturatedEmailBulkheadAndOpenEmailCircuitFromSlackChannel() throws Exception {
        when(notificationRepository.existsBySourceEventIdAndRecipientAndChannel(anyString(), anyString(), any()))
                .thenReturn(false);
        when(notificationRepository.save(any(NotificationEntity.class))).thenAnswer(inv -> inv.getArgument(0));
        when(attemptRepository.save(any(NotificationAttemptEntity.class))).thenAnswer(inv -> inv.getArgument(0));

        CountDownLatch slowEmailEntered = new CountDownLatch(1);
        CountDownLatch releaseSlowEmail = new CountDownLatch(1);
        doAnswer(inv -> {
            slowEmailEntered.countDown();
            releaseSlowEmail.await(5, TimeUnit.SECONDS);
            throw new MailSendException("SMTP stalled");
        }).when(emailSender).send(eq("slow@pulseops.local"), anyString(), anyString());

        UUID incidentId = UUID.randomUUID();
        ExecutorService executor = Executors.newSingleThreadExecutor();
        try {
            Future<?> slowFuture = executor.submit(() -> service.dispatch(
                    "evt-slow-email", "trace-bh", incidentId, "IncidentCreatedEvent",
                    NotificationChannel.EMAIL, "slow@pulseops.local", "Slow", "Body"
            ));
            assertThat(slowEmailEntered.await(3, TimeUnit.SECONDS)).isTrue();

            // Email bulkhead is saturated (1/1 permit busy): second email fails fast cleanly, Slack still delivers
            service.dispatch(
                    "evt-overflow-email", "trace-bh", incidentId, "IncidentCreatedEvent",
                    NotificationChannel.EMAIL, "overflow@pulseops.local", "Overflow", "Body"
            );
            service.dispatch(
                    "evt-slack-1", "trace-bh", incidentId, "EscalationTriggeredEvent",
                    NotificationChannel.SLACK, "https://hooks.slack.test/123", "Slack OK", "Isolated"
            );

            verify(slackSender, times(1)).send(eq("https://hooks.slack.test/123"), anyString(), anyString());
            assertThat(meterRegistry.get("pulseops.notifications.dispatched.total")
                    .tag("channel", "SLACK")
                    .tag("status", "SENT")
                    .counter()
                    .count()).isEqualTo(1.0);
            assertThat(meterRegistry.get("pulseops.notifications.dispatched.total")
                    .tag("channel", "EMAIL")
                    .tag("status", "FAILED_DLQ")
                    .counter()
                    .count()).isEqualTo(1.0);
            assertThat(circuitBreakerRegistry.circuitBreaker("slackDispatch").getState())
                    .isEqualTo(CircuitBreaker.State.CLOSED);

            releaseSlowEmail.countDown();
            slowFuture.get(5, TimeUnit.SECONDS);
        } finally {
            releaseSlowEmail.countDown();
            executor.shutdownNow();
        }
    }
}
