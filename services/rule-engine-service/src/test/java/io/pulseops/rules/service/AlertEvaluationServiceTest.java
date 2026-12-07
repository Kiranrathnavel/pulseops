package io.pulseops.rules.service;

import io.github.resilience4j.timelimiter.TimeLimiter;
import io.github.resilience4j.timelimiter.TimeLimiterConfig;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import io.pulseops.common.domain.AlertSeverity;
import io.pulseops.common.events.AlertReceivedEvent;
import io.pulseops.common.outbox.OutboxEventWriter;
import io.pulseops.rules.api.dto.RuleListCache;
import io.pulseops.rules.repository.ProcessedEventRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AlertEvaluationServiceTest {

    @Mock
    private RuleService ruleService;

    @Mock
    private ProcessedEventRepository processedEventRepository;

    @Mock
    private OutboxEventWriter outboxEventWriter;

    private SimpleMeterRegistry meterRegistry;
    private AlertEvaluationService service;

    @BeforeEach
    void setUp() {
        meterRegistry = new SimpleMeterRegistry();
        TimeLimiter fastTimeoutLimiter = TimeLimiter.of("ruleEvaluation", TimeLimiterConfig.custom()
                .timeoutDuration(Duration.ofMillis(80))
                .cancelRunningFuture(true)
                .build());
        service = new AlertEvaluationService(
                ruleService,
                new RuleEvaluator(),
                processedEventRepository,
                outboxEventWriter,
                meterRegistry,
                fastTimeoutLimiter
        );
    }

    @AfterEach
    void tearDown() {
        service.shutdownEvaluationPool();
    }

    @Test
    void failsFastWhenRuleEvaluationExceedsTimeLimiterBudget() {
        when(processedEventRepository.existsById("evt-slow-1")).thenReturn(false);
        when(ruleService.getActiveRules()).thenAnswer(inv -> {
            Thread.sleep(350);
            return new RuleListCache(List.of());
        });

        AlertReceivedEvent alert = new AlertReceivedEvent(
                UUID.randomUUID(),
                "evt-slow-1",
                Instant.parse("2026-12-07T10:00:00Z"),
                Instant.parse("2026-12-07T10:00:01Z"),
                "prometheus",
                "SlowQuery",
                AlertSeverity.CRITICAL,
                "fp-slow",
                Map.of(),
                Map.of()
        );

        long startMs = System.currentTimeMillis();
        assertThatThrownBy(() -> service.evaluateAndPublish("evt-slow-1", "trace-slow", alert))
                .isInstanceOf(RuleEvaluationTimeoutException.class);
        long elapsedMs = System.currentTimeMillis() - startMs;

        assertThat(elapsedMs).isLessThan(300L);
        assertThat(meterRegistry.get("pulseops.rule_engine.evaluation_timeouts").counter().count()).isEqualTo(1.0);
        verify(outboxEventWriter, never()).enqueue(any(), any(), any(), any(), any(), any());
        verify(processedEventRepository, never()).save(any());
    }
}
