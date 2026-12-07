package io.pulseops.common.outbox;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.github.resilience4j.core.IntervalFunction;
import io.github.resilience4j.micrometer.tagged.TaggedCircuitBreakerMetrics;
import io.github.resilience4j.micrometer.tagged.TaggedRetryMetrics;
import io.github.resilience4j.retry.Retry;
import io.github.resilience4j.retry.RetryConfig;
import io.github.resilience4j.retry.RetryRegistry;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.tracing.Tracer;
import io.micrometer.tracing.propagation.Propagator;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Duration;

@AutoConfiguration(afterName = {
        "org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration",
        "org.springframework.boot.autoconfigure.jdbc.DataSourceTransactionManagerAutoConfiguration",
        "org.springframework.boot.autoconfigure.jdbc.JdbcTemplateAutoConfiguration",
        "org.springframework.boot.autoconfigure.orm.jpa.HibernateJpaAutoConfiguration",
        "org.springframework.boot.autoconfigure.transaction.TransactionAutoConfiguration",
        "org.springframework.boot.autoconfigure.jackson.JacksonAutoConfiguration",
        "org.springframework.boot.autoconfigure.kafka.KafkaAutoConfiguration",
        "org.springframework.boot.actuate.autoconfigure.tracing.MicrometerTracingAutoConfiguration",
        "org.springframework.boot.actuate.autoconfigure.tracing.OpenTelemetryAutoConfiguration",
        "io.github.resilience4j.springboot3.circuitbreaker.autoconfigure.CircuitBreakerAutoConfiguration",
        "io.github.resilience4j.springboot3.retry.autoconfigure.RetryAutoConfiguration",
        "io.pulseops.common.kafka.PulseOpsKafkaAutoConfiguration"
})
@ConditionalOnClass({JdbcTemplate.class, KafkaTemplate.class, ObjectMapper.class})
@ConditionalOnBean(JdbcTemplate.class)
@ConditionalOnProperty(prefix = "pulseops.outbox", name = "enabled", havingValue = "true", matchIfMissing = true)
public class PulseOpsOutboxAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean
    public OutboxEventWriter outboxEventWriter(
            JdbcTemplate jdbcTemplate,
            ObjectMapper objectMapper,
            ObjectProvider<Tracer> tracerProvider,
            ObjectProvider<Propagator> propagatorProvider) {
        return new OutboxEventWriter(
                jdbcTemplate,
                objectMapper,
                tracerProvider.getIfAvailable(),
                propagatorProvider.getIfAvailable()
        );
    }

    @Bean
    @ConditionalOnMissingBean
    @ConditionalOnBean({TransactionTemplate.class})
    public OutboxPublisher outboxPublisher(
            JdbcTemplate jdbcTemplate,
            TransactionTemplate transactionTemplate,
            @Qualifier("outboxStringKafkaTemplate") KafkaTemplate<String, String> outboxKafkaTemplate,
            @Value("${pulseops.outbox.batch-size:100}") int batchSize,
            @Value("${pulseops.outbox.max-retries:20}") int maxRetries,
            @Value("${pulseops.outbox.send-timeout-ms:3000}") long sendTimeoutMs,
            ObjectProvider<Tracer> tracerProvider,
            ObjectProvider<Propagator> propagatorProvider,
            ObjectProvider<RetryRegistry> retryRegistryProvider,
            ObjectProvider<CircuitBreakerRegistry> circuitBreakerRegistryProvider,
            ObjectProvider<MeterRegistry> meterRegistryProvider) {
        MeterRegistry meterRegistry = meterRegistryProvider.getIfAvailable();
        Retry retry = resolveOutboxRetry(retryRegistryProvider.getIfAvailable(), meterRegistry);
        CircuitBreaker circuitBreaker = resolveOutboxCircuitBreaker(circuitBreakerRegistryProvider.getIfAvailable(), meterRegistry);
        return new OutboxPublisher(
                jdbcTemplate,
                transactionTemplate,
                outboxKafkaTemplate,
                batchSize,
                maxRetries,
                sendTimeoutMs,
                Clock.systemUTC(),
                tracerProvider.getIfAvailable(),
                propagatorProvider.getIfAvailable(),
                retry,
                circuitBreaker
        );
    }

    private Retry resolveOutboxRetry(RetryRegistry existingRegistry, MeterRegistry meterRegistry) {
        RetryConfig defaultConfig = RetryConfig.custom()
                .maxAttempts(2)
                .intervalFunction(IntervalFunction.ofExponentialBackoff(Duration.ofMillis(100), 2.0))
                .ignoreExceptions(CallNotPermittedException.class, InterruptedException.class)
                .build();
        if (existingRegistry != null) {
            return existingRegistry.retry("outboxKafkaPublish", defaultConfig);
        }
        RetryRegistry localRegistry = RetryRegistry.of(defaultConfig);
        if (meterRegistry != null) {
            TaggedRetryMetrics.ofRetryRegistry(localRegistry).bindTo(meterRegistry);
        }
        return localRegistry.retry("outboxKafkaPublish");
    }

    private CircuitBreaker resolveOutboxCircuitBreaker(
            CircuitBreakerRegistry existingRegistry,
            MeterRegistry meterRegistry) {
        CircuitBreakerConfig defaultConfig = CircuitBreakerConfig.custom()
                .slidingWindowType(CircuitBreakerConfig.SlidingWindowType.COUNT_BASED)
                .slidingWindowSize(6)
                .minimumNumberOfCalls(4)
                .failureRateThreshold(50.0f)
                .waitDurationInOpenState(Duration.ofSeconds(2))
                .permittedNumberOfCallsInHalfOpenState(2)
                .automaticTransitionFromOpenToHalfOpenEnabled(true)
                .build();
        if (existingRegistry != null) {
            return existingRegistry.circuitBreaker("outboxKafkaPublish", defaultConfig);
        }
        CircuitBreakerRegistry localRegistry = CircuitBreakerRegistry.of(defaultConfig);
        if (meterRegistry != null) {
            TaggedCircuitBreakerMetrics.ofCircuitBreakerRegistry(localRegistry).bindTo(meterRegistry);
        }
        return localRegistry.circuitBreaker("outboxKafkaPublish");
    }

    @Configuration
    @EnableScheduling
    @ConditionalOnProperty(prefix = "pulseops.outbox", name = "scheduler-enabled", havingValue = "true", matchIfMissing = true)
    static class OutboxSchedulerConfiguration {
    }
}
