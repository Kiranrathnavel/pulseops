package io.pulseops.rules.service;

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
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Service
@Slf4j
public class AlertEvaluationService {

    private final RuleService ruleService;
    private final RuleEvaluator ruleEvaluator;
    private final ProcessedEventRepository processedEventRepository;
    private final OutboxEventWriter outboxEventWriter;
    private final Counter unmatchedCounter;
    private final Clock clock = Clock.systemUTC();

    public AlertEvaluationService(
            RuleService ruleService,
            RuleEvaluator ruleEvaluator,
            ProcessedEventRepository processedEventRepository,
            OutboxEventWriter outboxEventWriter,
            ObjectProvider<MeterRegistry> meterRegistryProvider) {
        this.ruleService = ruleService;
        this.ruleEvaluator = ruleEvaluator;
        this.processedEventRepository = processedEventRepository;
        this.outboxEventWriter = outboxEventWriter;
        MeterRegistry registry = meterRegistryProvider.getIfAvailable();
        this.unmatchedCounter = registry != null
                ? registry.counter("pulseops.rule_engine.unmatched_alerts")
                : null;
    }

    @Transactional
    public void evaluateAndPublish(String envelopeEventId, String traceId, AlertReceivedEvent alert) {
        if (processedEventRepository.existsById(envelopeEventId)) {
            log.info("Skipping already processed {} event_id={}", KafkaTopics.ALERT_RAW, envelopeEventId);
            return;
        }

        Instant now = Instant.now(clock);
        List<RuleResponse> activeRules = ruleService.getActiveRules().rules();
        Optional<RuleResponse> match = ruleEvaluator.evaluate(alert, activeRules);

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
}
