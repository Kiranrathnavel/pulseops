package io.pulseops.common.observability;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.boot.actuate.autoconfigure.metrics.MeterRegistryCustomizer;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static org.assertj.core.api.Assertions.assertThat;

class PulseOpsObservabilityAutoConfigurationTest {

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(PulseOpsObservabilityAutoConfiguration.class))
            .withBean(SimpleMeterRegistry.class, SimpleMeterRegistry::new);

    @Test
    @SuppressWarnings("unchecked")
    void registersCommonApplicationAndEnvironmentTags() {
        contextRunner
                .withPropertyValues(
                        "spring.application.name=alert-ingestion-service",
                        "pulseops.observability.env=ci"
                )
                .run(context -> {
                    assertThat(context).hasSingleBean(MeterRegistryCustomizer.class);
                    SimpleMeterRegistry registry = context.getBean(SimpleMeterRegistry.class);
                    MeterRegistryCustomizer<SimpleMeterRegistry> customizer = context.getBean(MeterRegistryCustomizer.class);
                    customizer.customize(registry);

                    Counter counter = registry.counter("pulseops.test.events");
                    counter.increment();
                    assertThat(counter.getId().getTag("application")).isEqualTo("alert-ingestion-service");
                    assertThat(counter.getId().getTag("env")).isEqualTo("ci");
                });
    }
}
