package io.pulseops.notification.service;

import io.pulseops.common.domain.IncidentPriority;
import io.pulseops.common.domain.IncidentStatus;
import io.pulseops.common.events.IncidentCreatedEvent;
import io.pulseops.common.events.KafkaTopics;
import io.pulseops.common.kafka.PulseOpsEventPublisher;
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

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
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
    private PulseOpsEventPublisher eventPublisher;

    private NotificationDispatchService service;

    @BeforeEach
    void setUp() {
        when(emailSender.channel()).thenReturn(NotificationChannel.EMAIL);
        RetryTemplate fastRetry = RetryTemplate.builder()
                .maxAttempts(3)
                .fixedBackoff(1L)
                .retryOn(Exception.class)
                .build();
        service = new NotificationDispatchService(
                notificationRepository,
                attemptRepository,
                List.of(emailSender),
                fastRetry,
                eventPublisher,
                "oncall@pulseops.local",
                "",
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
        verify(eventPublisher).publish(eq(KafkaTopics.NOTIFICATION_FAILED_DLQ), anyString(), any());
        verify(eventPublisher, never()).publish(eq(KafkaTopics.NOTIFICATION_DISPATCHED), anyString(), any());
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
        verify(eventPublisher).publish(eq(KafkaTopics.NOTIFICATION_DISPATCHED), anyString(), any());
    }
}
