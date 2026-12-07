package io.pulseops.rules.service;

/**
 * Thrown when rule evaluation exceeds its Resilience4j TimeLimiter budget.
 */
public class RuleEvaluationTimeoutException extends RuntimeException {

    public RuleEvaluationTimeoutException(String message, Throwable cause) {
        super(message, cause);
    }
}
