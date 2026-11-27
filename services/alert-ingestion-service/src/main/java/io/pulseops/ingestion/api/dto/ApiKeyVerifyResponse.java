package io.pulseops.ingestion.api.dto;

public record ApiKeyVerifyResponse(boolean valid, String principal, String roles) {
}
