package io.pulseops.common.outbox;

import io.pulseops.common.kafka.PulseOpsKafkaAutoConfiguration;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.jackson.JacksonAutoConfiguration;
import org.springframework.boot.autoconfigure.transaction.TransactionAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;

import static org.assertj.core.api.Assertions.assertThat;

class PulseOpsOutboxAutoConfigurationTest {

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(
                    JacksonAutoConfiguration.class,
                    TransactionAutoConfiguration.class,
                    PulseOpsKafkaAutoConfiguration.class,
                    PulseOpsOutboxAutoConfiguration.class
            ));

    @Test
    void registersOutboxWriterAndPublisherWhenJdbcAndTransactionExist() {
        contextRunner
                .withBean(JdbcTemplate.class, () -> Mockito.mock(JdbcTemplate.class))
                .withBean(PlatformTransactionManager.class, () -> Mockito.mock(PlatformTransactionManager.class))
                .run(context -> {
                    assertThat(context).hasSingleBean(OutboxEventWriter.class);
                    assertThat(context).hasSingleBean(OutboxPublisher.class);
                    assertThat(context).hasBean("outboxStringKafkaTemplate");
                });
    }

    @Test
    void backsOffWhenJdbcTemplateMissingOrOutboxDisabled() {
        contextRunner.run(context -> {
            assertThat(context).doesNotHaveBean(OutboxEventWriter.class);
            assertThat(context).doesNotHaveBean(OutboxPublisher.class);
        });

        contextRunner
                .withBean(JdbcTemplate.class, () -> Mockito.mock(JdbcTemplate.class))
                .withBean(PlatformTransactionManager.class, () -> Mockito.mock(PlatformTransactionManager.class))
                .withPropertyValues("pulseops.outbox.enabled=false")
                .run(context -> {
                    assertThat(context).doesNotHaveBean(OutboxEventWriter.class);
                    assertThat(context).doesNotHaveBean(OutboxPublisher.class);
                });
    }
}
