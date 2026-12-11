package io.pulseops.rules.service;

import io.github.resilience4j.timelimiter.TimeLimiter;
import io.github.resilience4j.timelimiter.TimeLimiterConfig;
import io.github.resilience4j.timelimiter.TimeLimiterRegistry;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.pulseops.common.events.AlertEvaluatedEvent;
import io.pulseops.common.events.AlertReceivedEvent;
import io.pulseops.common.events.EventEnvelope;
import io.pulseops.common.events.KafkaTopics;
import io.pulseops.common.outbox.OutboxEventWriter;
import io.pulseops.rules.api.dto.RuleResponse;
import io.pulseops.rules.domain.ProcessedEventEntity;
import io.pulseops.rules.repository.ProcessedEventRepository;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;

@Service
@Slf4j
public class AlertEvaluationService {

    private final RuleService ruleService;
    private final RuleEvaluator ruleEvaluator;
    private final ProcessedEventRepository processedEventRepository;
    private final OutboxEventWriter outboxEventWriter;
    @Nullable
    private final TransactionTemplate transactionTemplate;
    private final TimeLimiter evaluationTimeLimiter;
    private final ExecutorService evaluationExecutor;
    private final Counter unmatchedCounter;
    private final Counter timeoutCounter;
    private final Clock clock = Clock.systemUTC();

    @Autowired
    public AlertEvaluationService(
            RuleService ruleService,
            RuleEvaluator ruleEvaluator,
            ProcessedEventRepository processedEventRepository,
            OutboxEventWriter outboxEventWriter,
            ObjectProvider<TransactionTemplate> transactionTemplateProvider,
            ObjectProvider<MeterRegistry> meterRegistryProvider,
            ObjectProvider<TimeLimiterRegistry> timeLimiterRegistryProvider) {
        this(
                ruleService,
                ruleEvaluator,
                processedEventRepository,
                outboxEventWriter,
                transactionTemplateProvider.getIfAvailable(),
                meterRegistryProvider.getIfAvailable(),
                resolveTimeLimiter(timeLimiterRegistryProvider.getIfAvailable())
        );
    }

    AlertEvaluationService(
            RuleService ruleService,
            RuleEvaluator ruleEvaluator,
            ProcessedEventRepository processedEventRepository,
            OutboxEventWriter outboxEventWriter,
            MeterRegistry registry,
            TimeLimiter evaluationTimeLimiter) {
        this(ruleService, ruleEvaluator, processedEventRepository, outboxEventWriter, null, registry, evaluationTimeLimiter);
    }

    AlertEvaluationService(
            RuleService ruleService,
            RuleEvaluator ruleEvaluator,
            ProcessedEventRepository processedEventRepository,
            OutboxEventWriter outboxEventWriter,
            @Nullable TransactionTemplate transactionTemplate,
            MeterRegistry registry,
            TimeLimiter evaluationTimeLimiter) {
        this.ruleService = ruleService;
        this.ruleEvaluator = ruleEvaluator;
        this.processedEventRepository = processedEventRepository;
        this.outboxEventWriter = outboxEventWriter;
        this.transactionTemplate = transactionTemplate;
        this.evaluationTimeLimiter = evaluationTimeLimiter;
        AtomicInteger threadId = new AtomicInteger(1);
        this.evaluationExecutor = Executors.newFixedThreadPool(4, runnable -> {
            Thread thread = new Thread(runnable, "rule-eval-" + threadId.getAndIncrement());
            thread.setDaemon(true);
            return thread;
        });
        this.unmatchedCounter = registry != null
                ? registry.counter("pulseops.rule_engine.unmatched_alerts")
                : null;
        this.timeoutCounter = registry != null
                ? registry.counter("pulseops.rule_engine.evaluation_timeouts")
                : null;
    }

    private static TimeLimiter resolveTimeLimiter(TimeLimiterRegistry registry) {
        TimeLimiterConfig config = TimeLimiterConfig.custom()
                .timeoutDuration(Duration.ofMillis(100))
                .cancelRunningFuture(true)
                .build();
        return registry != null
                ? registry.timeLimiter("ruleEvaluation", config)
                : TimeLimiter.of("ruleEvaluation", config);
    }

    @PreDestroy
    public void shutdownEvaluationPool() {
        evaluationExecutor.shutdownNow();
    }

    public void evaluateAndPublish(String envelopeEventId, String traceId, AlertReceivedEvent alert) {
        if (processedEventRepository.existsById(envelopeEventId)) {
            log.info("Skipping already processed {} event_id={}", KafkaTopics.ALERT_RAW, envelopeEventId);
            return;
        }

        Instant now = Instant.now(clock);
        Optional<RuleResponse> match = evaluateWithTimeLimit(alert);

        Runnable persistResult = () -> persistEvaluationOutcome(envelopeEventId, traceId, alert, match, now);
        if (transactionTemplate != null) {
            transactionTemplate.executeWithoutResult(status -> persistResult.run());
        } else {
            persistResult.run();
        }
    }

    private void persistEvaluationOutcome(
            String envelopeEventId,
            String traceId,
            AlertReceivedEvent alert,
            Optional<RuleResponse> match,
            Instant now) {
        if (processedEventRepository.existsById(envelopeEventId)) {
            return;
        }

        if (match.isEmpty()) {
            log.info("No matching rule for alert event_id={} source={} alert_name={}; discarding",
                    alert.eventId(), alert.source(), alert.alertName());
            if (unmatchedCounter != null) {
                unmatchedCounter.increment();
            }
            processedEventRepository.save(ProcessedEventEntity.record(envelopeEventId, KafkaTopics.ALERT_RAW, now));
            return;
        }

        RuleResponse matchedRule = match.get();
        AlertEvaluatedEvent evaluated = new AlertEvaluatedEvent(
                alert.alertId(),
                alert.eventId(),
                alert.occurredAt(),
                now,
                alert.source(),
                alert.alertName(),
                alert.severity(),
                alert.alertFingerprint(),
                alert.labels(),
                matchedRule.id(),
                matchedRule.name(),
                matchedRule.priorityMapping(),
                matchedRule.dedupWindowSeconds(),
                matchedRule.escalationPolicyId()
        );
        EventEnvelope<AlertEvaluatedEvent> envelope = EventEnvelope.of(
                alert.eventId(),
                AlertEvaluatedEvent.EVENT_TYPE,
                alert.occurredAt(),
                now,
                traceId != null ? traceId : UUID.randomUUID().toString(),
                evaluated
        );

        outboxEventWriter.enqueue(
                "RuleEvaluation",
                alert.alertFingerprint(),
                AlertEvaluatedEvent.EVENT_TYPE,
                KafkaTopics.ALERT_EVALUATED,
                alert.alertFingerprint(),
                envelope
        );
        processedEventRepository.save(ProcessedEventEntity.record(envelopeEventId, KafkaTopics.ALERT_RAW, now));
    }

    private Optional<RuleResponse> evaluateWithTimeLimit(AlertReceivedEvent alert) {
        Map<String, String> mdcContext = MDC.getCopyOfContextMap();
        Callable<Optional<RuleResponse>> task = () -> {
            if (mdcContext != null) {
                MDC.setContextMap(mdcContext);
            }
            try {
                List<RuleResponse> activeRules = ruleService.getActiveRules().rules();
                return ruleEvaluator.evaluate(alert, activeRules);
            } finally {
                MDC.clear();
            }
        };
        try {
            return evaluationTimeLimiter.executeFutureSupplier(() -> evaluationExecutor.submit(task));
        } catch (TimeoutException ex) {
            if (timeoutCounter != null) {
                timeoutCounter.increment();
            }
            log.warn("Rule evaluation exceeded TimeLimiter budget ({}ms) for event_id={} source={} alert_name={}",
                    evaluationTimeLimiter.getTimeLimiterConfig().getTimeoutDuration().toMillis(),
                    alert.eventId(), alert.source(), alert.alertName());
            throw new RuleEvaluationTimeoutException("Rule evaluation exceeded configured timeout", ex);
        } catch (RuntimeException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new IllegalStateException("Rule evaluation failed unexpectedly", ex);
        }
    }
}
