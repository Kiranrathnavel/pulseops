package io.pulseops.common.observability;

import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.actuate.autoconfigure.metrics.MeterRegistryCustomizer;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.context.annotation.Bean;

@AutoConfiguration
@ConditionalOnClass({MeterRegistry.class, MeterRegistryCustomizer.class})
public class PulseOpsObservabilityAutoConfiguration {

    @Bean
    public MeterRegistryCustomizer<MeterRegistry> pulseOpsCommonMetricTags(
            @Value("${spring.application.name:pulseops-service}") String applicationName,
            @Value("${pulseops.observability.env:${PULSEOPS_ENV:local}}") String environment) {
        return registry -> registry.config().commonTags(
                "application", applicationName,
                "env", environment
        );
    }
}
