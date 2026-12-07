package io.pulseops.common.outbox;

import com.fasterxml.jackson.databind.ObjectMapper;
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
            ObjectProvider<Propagator> propagatorProvider) {
        return new OutboxPublisher(
                jdbcTemplate,
                transactionTemplate,
                outboxKafkaTemplate,
                batchSize,
                maxRetries,
                sendTimeoutMs,
                Clock.systemUTC(),
                tracerProvider.getIfAvailable(),
                propagatorProvider.getIfAvailable()
        );
    }

    @Configuration
    @EnableScheduling
    @ConditionalOnProperty(prefix = "pulseops.outbox", name = "scheduler-enabled", havingValue = "true", matchIfMissing = true)
    static class OutboxSchedulerConfiguration {
    }
}
