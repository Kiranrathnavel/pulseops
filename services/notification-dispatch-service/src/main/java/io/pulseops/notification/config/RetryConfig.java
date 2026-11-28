package io.pulseops.notification.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.retry.support.RetryTemplate;
import org.springframework.retry.support.RetryTemplateBuilder;

@Configuration
public class RetryConfig {

    @Bean
    public RetryTemplate notificationRetryTemplate(
            @Value("${pulseops.notification.retry.max-attempts:3}") int maxAttempts,
            @Value("${pulseops.notification.retry.initial-interval-ms:1000}") long initialIntervalMs,
            @Value("${pulseops.notification.retry.multiplier:5.0}") double multiplier,
            @Value("${pulseops.notification.retry.max-interval-ms:30000}") long maxIntervalMs) {
        long safeInitialMs = Math.max(1L, initialIntervalMs);
        RetryTemplateBuilder builder = RetryTemplate.builder()
                .maxAttempts(Math.max(1, maxAttempts))
                .retryOn(Exception.class);
        if (multiplier > 1.0) {
            return builder.exponentialBackoff(safeInitialMs, multiplier, Math.max(safeInitialMs, maxIntervalMs)).build();
        }
        return builder.fixedBackoff(safeInitialMs).build();
    }
}
