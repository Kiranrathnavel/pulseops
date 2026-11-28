package io.pulseops.incident.config;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

@Configuration
@EnableScheduling
@ConditionalOnProperty(prefix = "pulseops.incident.auto-close", name = "scheduler-enabled", havingValue = "true", matchIfMissing = true)
public class IncidentSchedulerConfig {
}
