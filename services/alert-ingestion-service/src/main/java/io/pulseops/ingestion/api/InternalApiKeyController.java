package io.pulseops.ingestion.api;

import io.pulseops.ingestion.api.dto.ApiKeyVerifyRequest;
import io.pulseops.ingestion.api.dto.ApiKeyVerifyResponse;
import io.pulseops.ingestion.service.ApiKeyService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/internal/v1/api-keys")
@RequiredArgsConstructor
public class InternalApiKeyController {

    private final ApiKeyService apiKeyService;

    @PostMapping("/verify")
    public ApiKeyVerifyResponse verifyApiKey(@RequestBody ApiKeyVerifyRequest request) {
        return apiKeyService.verify(request.apiKey());
    }
}
