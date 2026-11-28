package io.pulseops.notification.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.retry.support.RetryTemplate;

@Configuration
public class RetryConfig {

    @Bean
    public RetryTemplate notificationRetryTemplate(
            @Value("${pulseops.notification.retry.max-attempts:3}") int maxAttempts,
            @Value("${pulseops.notification.retry.initial-interval-ms:1000}") long initialIntervalMs,
            @Value("${pulseops.notification.retry.multiplier:5.0}") double multiplier,
            @Value("${pulseops.notification.retry.max-interval-ms:30000}") long maxIntervalMs) {
        return RetryTemplate.builder()
                .maxAttempts(Math.max(1, maxAttempts))
                .exponentialBackoff(Math.max(1L, initialIntervalMs), multiplier, Math.max(1L, maxIntervalMs))
                .retryOn(Exception.class)
                .build();
    }
}
