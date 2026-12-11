package io.pulseops.notification.service;

import io.pulseops.common.domain.IncidentStatus;
import io.pulseops.common.events.EscalationTriggeredEvent;
import io.pulseops.common.events.EventEnvelope;
import io.pulseops.common.events.IncidentCreatedEvent;
import io.pulseops.common.events.IncidentStateChangedEvent;
import io.pulseops.common.events.KafkaTopics;
import io.pulseops.common.events.NotificationDispatchedEvent;
import io.pulseops.common.events.NotificationFailedDlqEvent;
import io.pulseops.common.exception.ResourceNotFoundException;
import io.pulseops.common.outbox.OutboxEventWriter;
import io.pulseops.notification.api.dto.NotificationResponse;
import io.pulseops.notification.domain.NotificationAttemptEntity;
import io.pulseops.notification.domain.NotificationChannel;
import io.pulseops.notification.domain.NotificationEntity;
import io.pulseops.notification.domain.NotificationStatus;
import io.github.resilience4j.bulkhead.Bulkhead;
import io.github.resilience4j.bulkhead.BulkheadConfig;
import io.github.resilience4j.bulkhead.BulkheadFullException;
import io.github.resilience4j.bulkhead.BulkheadRegistry;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import io.pulseops.notification.repository.NotificationAttemptRepository;
import io.pulseops.notification.repository.NotificationRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.retry.support.RetryTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;

@Service
@Slf4j
public class NotificationDispatchService {

    private final NotificationRepository notificationRepository;
    private final NotificationAttemptRepository attemptRepository;
    private final Map<NotificationChannel, NotificationChannelSender> senders;
    private final RetryTemplate retryTemplate;
    private final OutboxEventWriter outboxEventWriter;
    private final TransactionTemplate transactionTemplate;
    private final String defaultEmailRecipient;
    private final String defaultSlackWebhookUrl;
    private final BulkheadRegistry bulkheadRegistry;
    private final CircuitBreakerRegistry circuitBreakerRegistry;
    private final MeterRegistry meterRegistry;
    private final Clock clock;

    @Autowired
    public NotificationDispatchService(
            NotificationRepository notificationRepository,
            NotificationAttemptRepository attemptRepository,
            List<NotificationChannelSender> senderList,
            RetryTemplate retryTemplate,
            OutboxEventWriter outboxEventWriter,
            TransactionTemplate transactionTemplate,
            @Value("${pulseops.notification.default-email-recipient:oncall@pulseops.local}") String defaultEmailRecipient,
            @Value("${pulseops.notification.default-slack-webhook-url:}") String defaultSlackWebhookUrl,
            ObjectProvider<BulkheadRegistry> bulkheadRegistryProvider,
            ObjectProvider<CircuitBreakerRegistry> circuitBreakerRegistryProvider,
            ObjectProvider<MeterRegistry> meterRegistryProvider) {
        this(
                notificationRepository,
                attemptRepository,
                senderList,
                retryTemplate,
                outboxEventWriter,
                transactionTemplate,
                defaultEmailRecipient,
                defaultSlackWebhookUrl,
                bulkheadRegistryProvider.getIfAvailable(NotificationDispatchService::defaultBulkheadRegistry),
                circuitBreakerRegistryProvider.getIfAvailable(NotificationDispatchService::defaultCircuitBreakerRegistry),
                meterRegistryProvider.getIfAvailable(SimpleMeterRegistry::new),
                Clock.systemUTC()
        );
    }

    NotificationDispatchService(
            NotificationRepository notificationRepository,
            NotificationAttemptRepository attemptRepository,
            List<NotificationChannelSender> senderList,
            RetryTemplate retryTemplate,
            OutboxEventWriter outboxEventWriter,
            TransactionTemplate transactionTemplate,
            String defaultEmailRecipient,
            String defaultSlackWebhookUrl,
            Clock clock) {
        this(
                notificationRepository,
                attemptRepository,
                senderList,
                retryTemplate,
                outboxEventWriter,
                transactionTemplate,
                defaultEmailRecipient,
                defaultSlackWebhookUrl,
                defaultBulkheadRegistry(),
                defaultCircuitBreakerRegistry(),
                new SimpleMeterRegistry(),
                clock
        );
    }

    NotificationDispatchService(
            NotificationRepository notificationRepository,
            NotificationAttemptRepository attemptRepository,
            List<NotificationChannelSender> senderList,
            RetryTemplate retryTemplate,
            OutboxEventWriter outboxEventWriter,
            TransactionTemplate transactionTemplate,
            String defaultEmailRecipient,
            String defaultSlackWebhookUrl,
            MeterRegistry meterRegistry,
            Clock clock) {
        this(
                notificationRepository,
                attemptRepository,
                senderList,
                retryTemplate,
                outboxEventWriter,
                transactionTemplate,
                defaultEmailRecipient,
                defaultSlackWebhookUrl,
                defaultBulkheadRegistry(),
                defaultCircuitBreakerRegistry(),
                meterRegistry,
                clock
        );
    }

    NotificationDispatchService(
            NotificationRepository notificationRepository,
            NotificationAttemptRepository attemptRepository,
            List<NotificationChannelSender> senderList,
            RetryTemplate retryTemplate,
            OutboxEventWriter outboxEventWriter,
            TransactionTemplate transactionTemplate,
            String defaultEmailRecipient,
            String defaultSlackWebhookUrl,
            BulkheadRegistry bulkheadRegistry,
            CircuitBreakerRegistry circuitBreakerRegistry,
            MeterRegistry meterRegistry,
            Clock clock) {
        this.notificationRepository = notificationRepository;
        this.attemptRepository = attemptRepository;
        this.senders = new EnumMap<>(NotificationChannel.class);
        for (NotificationChannelSender sender : senderList) {
            this.senders.put(sender.channel(), sender);
        }
        this.retryTemplate = retryTemplate;
        this.outboxEventWriter = outboxEventWriter;
        this.transactionTemplate = transactionTemplate;
        this.defaultEmailRecipient = defaultEmailRecipient;
        this.defaultSlackWebhookUrl = defaultSlackWebhookUrl;
        this.bulkheadRegistry = bulkheadRegistry;
        this.circuitBreakerRegistry = circuitBreakerRegistry;
        this.meterRegistry = meterRegistry;
        this.clock = clock;
    }

    private static BulkheadRegistry defaultBulkheadRegistry() {
        return BulkheadRegistry.of(BulkheadConfig.custom()
                .maxConcurrentCalls(5)
                .maxWaitDuration(Duration.ZERO)
                .build());
    }

    private static CircuitBreakerRegistry defaultCircuitBreakerRegistry() {
        return CircuitBreakerRegistry.of(CircuitBreakerConfig.custom()
                .slidingWindowType(CircuitBreakerConfig.SlidingWindowType.COUNT_BASED)
                .slidingWindowSize(6)
                .minimumNumberOfCalls(4)
                .failureRateThreshold(50.0f)
                .waitDurationInOpenState(Duration.ofSeconds(10))
                .permittedNumberOfCallsInHalfOpenState(2)
                .automaticTransitionFromOpenToHalfOpenEnabled(true)
                .ignoreExceptions(BulkheadFullException.class)
                .build());
    }

    public void handleIncidentCreated(String sourceEventId, String traceId, IncidentCreatedEvent event) {
        String subject = "[" + event.priority() + "] New Incident: " + event.title();
        String body = String.format(
                "Incident %s opened from %s (%s). Priority: %s. Status: %s.",
                event.incidentId(), event.source(), event.alertName(), event.priority(), event.status());

        dispatch(sourceEventId, traceId, event.incidentId(), IncidentCreatedEvent.EVENT_TYPE,
                NotificationChannel.EMAIL, defaultEmailRecipient, subject, body);

        if (defaultSlackWebhookUrl != null && !defaultSlackWebhookUrl.isBlank()) {
            dispatch(sourceEventId, traceId, event.incidentId(), IncidentCreatedEvent.EVENT_TYPE,
                    NotificationChannel.SLACK, defaultSlackWebhookUrl.trim(), subject, body);
        }
    }

    public void handleIncidentStateChanged(String sourceEventId, String traceId, IncidentStateChangedEvent event) {
        if (event.newStatus() != IncidentStatus.ACKNOWLEDGED && event.newStatus() != IncidentStatus.RESOLVED) {
            return;
        }
        String subject = "[" + event.priority() + "] Incident " + event.newStatus() + ": " + event.title();
        String body = String.format(
                "Incident %s transitioned from %s to %s by %s. Reason: %s",
                event.incidentId(), event.previousStatus(), event.newStatus(), event.changedBy(), event.reason());

        dispatch(sourceEventId, traceId, event.incidentId(), IncidentStateChangedEvent.EVENT_TYPE,
                NotificationChannel.EMAIL, defaultEmailRecipient, subject, body);
    }

    public void handleEscalationTriggered(String sourceEventId, String traceId, EscalationTriggeredEvent event) {
        String recipient = (event.targetRecipientEmail() == null || event.targetRecipientEmail().isBlank())
                ? defaultEmailRecipient
                : event.targetRecipientEmail().trim();
        String subject = "[" + event.priority() + "] Tier-" + event.tier() + " Escalation: " + event.incidentTitle();
        String body = String.format(
                "Incident %s escalated to Tier %d (%s). Immediate response requested.",
                event.incidentId(), event.tier(), event.targetStatus());

        dispatch(sourceEventId, traceId, event.incidentId(), EscalationTriggeredEvent.EVENT_TYPE,
                NotificationChannel.EMAIL, recipient, subject, body);

        String slackTarget = (event.slackWebhookUrl() != null && !event.slackWebhookUrl().isBlank())
                ? event.slackWebhookUrl().trim()
                : (defaultSlackWebhookUrl == null ? "" : defaultSlackWebhookUrl.trim());
        if (!slackTarget.isBlank()) {
            dispatch(sourceEventId, traceId, event.incidentId(), EscalationTriggeredEvent.EVENT_TYPE,
                    NotificationChannel.SLACK, slackTarget, subject, body);
        }
    }

    public void dispatch(
            String sourceEventId,
            String traceId,
            UUID incidentId,
            String eventType,
            NotificationChannel channel,
            String recipient,
            String subject,
            String body) {
        if (notificationRepository.existsBySourceEventIdAndRecipientAndChannel(sourceEventId, recipient, channel)) {
            log.info("Skipping duplicate notification source_event_id={} channel={} recipient={}",
                    sourceEventId, channel, recipient);
            return;
        }

        Instant start = Instant.now(clock);
        NotificationEntity entity;
        try {
            entity = notificationRepository.save(NotificationEntity.pending(
                    sourceEventId, incidentId, eventType, channel, recipient, subject, body, start));
        } catch (DataIntegrityViolationException ex) {
            log.info("Duplicate notification skipped via DB constraint source_event_id={} channel={} recipient={}",
                    sourceEventId, channel, recipient);
            return;
        }

        NotificationChannelSender sender = senders.get(channel);
        if (sender == null) {
            throw new IllegalStateException("No sender configured for channel " + channel);
        }

        String resilienceKey = resilienceInstanceName(channel);
        Bulkhead bulkhead = bulkheadRegistry.bulkhead(resilienceKey);
        CircuitBreaker circuitBreaker = circuitBreakerRegistry.circuitBreaker(resilienceKey);
        Runnable guardedSend = Bulkhead.decorateRunnable(
                bulkhead,
                CircuitBreaker.decorateRunnable(circuitBreaker, () -> sender.send(recipient, subject, body))
        );

        AtomicInteger attemptCounter = new AtomicInteger(0);
        try {
            retryTemplate.execute(context -> {
                int attemptNumber = attemptCounter.incrementAndGet();
                try {
                    guardedSend.run();
                    attemptRepository.save(NotificationAttemptEntity.record(
                            entity.getId(), attemptNumber, true, null, Instant.now(clock)));
                    return null;
                } catch (CallNotPermittedException | BulkheadFullException fastFailEx) {
                    context.setExhaustedOnly();
                    attemptRepository.save(NotificationAttemptEntity.record(
                            entity.getId(), attemptNumber, false, fastFailEx.getMessage(), Instant.now(clock)));
                    throw fastFailEx;
                } catch (Exception ex) {
                    attemptRepository.save(NotificationAttemptEntity.record(
                            entity.getId(), attemptNumber, false, ex.getMessage(), Instant.now(clock)));
                    throw ex;
                }
            });

            Instant sentAt = Instant.now(clock);
            transactionTemplate.executeWithoutResult(txStatus -> {
                entity.markSent(attemptCounter.get(), sentAt);
                notificationRepository.save(entity);

                NotificationDispatchedEvent dispatched = new NotificationDispatchedEvent(
                        entity.getId(),
                        sourceEventId,
                        incidentId,
                        channel.name(),
                        recipient,
                        NotificationStatus.SENT.name(),
                        entity.getAttempts(),
                        sentAt
                );
                outboxEventWriter.enqueue(
                        "Notification",
                        entity.getId().toString(),
                        NotificationDispatchedEvent.EVENT_TYPE,
                        KafkaTopics.NOTIFICATION_DISPATCHED,
                        entity.getId().toString(),
                        EventEnvelope.of(
                                UUID.randomUUID().toString(),
                                NotificationDispatchedEvent.EVENT_TYPE,
                                sentAt,
                                sentAt,
                                traceId != null ? traceId : outboxEventWriter.currentTraceIdOrFallback(UUID.randomUUID().toString()),
                                dispatched
                        )
                );
            });
            recordDispatchMetric(channel, NotificationStatus.SENT);
        } catch (Exception finalEx) {
            Instant failedAt = Instant.now(clock);
            String errorMsg = finalEx.getMessage() == null ? finalEx.getClass().getSimpleName() : finalEx.getMessage();

            log.error("Notification delivery failed after {} attempts notification_id={} channel={} recipient={}; routing to DLQ",
                    attemptCounter.get(), entity.getId(), channel, recipient, finalEx);

            transactionTemplate.executeWithoutResult(txStatus -> {
                entity.markFailedDlq(attemptCounter.get(), errorMsg, failedAt);
                notificationRepository.save(entity);

                NotificationFailedDlqEvent dlqEvent = new NotificationFailedDlqEvent(
                        entity.getId(),
                        sourceEventId,
                        incidentId,
                        channel.name(),
                        recipient,
                        errorMsg,
                        entity.getAttempts(),
                        failedAt
                );
                outboxEventWriter.enqueue(
                        "Notification",
                        entity.getId().toString(),
                        NotificationFailedDlqEvent.EVENT_TYPE,
                        KafkaTopics.NOTIFICATION_FAILED_DLQ,
                        entity.getId().toString(),
                        EventEnvelope.of(
                                UUID.randomUUID().toString(),
                                NotificationFailedDlqEvent.EVENT_TYPE,
                                failedAt,
                                failedAt,
                                traceId != null ? traceId : outboxEventWriter.currentTraceIdOrFallback(UUID.randomUUID().toString()),
                                dlqEvent
                        )
                );
            });
            recordDispatchMetric(channel, NotificationStatus.FAILED_DLQ);
        }
    }

    private String resilienceInstanceName(NotificationChannel channel) {
        return switch (channel) {
            case EMAIL -> "emailDispatch";
            case SLACK -> "slackDispatch";
        };
    }

    private void recordDispatchMetric(NotificationChannel channel, NotificationStatus status) {
        Counter.builder("pulseops.notifications.dispatched.total")
                .description("Total notification dispatches by channel and status")
                .tag("channel", channel.name())
                .tag("status", status.name())
                .register(meterRegistry)
                .increment();
    }

    @Transactional(readOnly = true)
    public Page<NotificationResponse> listNotifications(UUID incidentId, NotificationStatus status, Pageable pageable) {
        Page<NotificationEntity> page;
        if (incidentId != null && status != null) {
            page = notificationRepository.findByIncidentIdAndStatus(incidentId, status, pageable);
        } else if (incidentId != null) {
            page = notificationRepository.findByIncidentId(incidentId, pageable);
        } else if (status != null) {
            page = notificationRepository.findByStatus(status, pageable);
        } else {
            page = notificationRepository.findAll(pageable);
        }
        List<UUID> notificationIds = page.getContent().stream().map(NotificationEntity::getId).toList();
        Map<UUID, List<NotificationResponse.NotificationAttemptResponse>> attemptsByNotification = notificationIds.isEmpty()
                ? Map.of()
                : attemptRepository.findByNotificationIdInOrderByNotificationIdAscAttemptNumberAsc(notificationIds)
                        .stream()
                        .collect(Collectors.groupingBy(
                                NotificationAttemptEntity::getNotificationId,
                                Collectors.mapping(this::toAttemptResponse, Collectors.toList())
                        ));
        return page.map(entity -> toResponse(entity, attemptsByNotification.getOrDefault(entity.getId(), List.of())));
    }

    @Transactional(readOnly = true)
    public NotificationResponse getNotification(UUID id) {
        NotificationEntity entity = notificationRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Notification", id));
        List<NotificationResponse.NotificationAttemptResponse> attempts = attemptRepository
                .findByNotificationIdOrderByAttemptNumberAsc(id)
                .stream()
                .map(this::toAttemptResponse)
                .toList();
        return toResponse(entity, attempts);
    }

    private NotificationResponse.NotificationAttemptResponse toAttemptResponse(NotificationAttemptEntity attempt) {
        return new NotificationResponse.NotificationAttemptResponse(
                attempt.getId(),
                attempt.getAttemptNumber(),
                attempt.getStatus(),
                attempt.getErrorMessage(),
                attempt.getAttemptedAt()
        );
    }

    private NotificationResponse toResponse(
            NotificationEntity entity,
            List<NotificationResponse.NotificationAttemptResponse> attempts) {
        return new NotificationResponse(
                entity.getId(),
                entity.getSourceEventId(),
                entity.getIncidentId(),
                entity.getEventType(),
                entity.getChannel(),
                entity.getRecipient(),
                entity.getSubject(),
                entity.getBody(),
                entity.getStatus(),
                entity.getAttempts(),
                entity.getLastError(),
                entity.getDispatchedAt(),
                entity.getCreatedAt(),
                entity.getUpdatedAt(),
                attempts
        );
    }
}
