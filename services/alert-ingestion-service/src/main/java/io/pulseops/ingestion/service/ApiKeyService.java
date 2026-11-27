package io.pulseops.ingestion.service;

import io.pulseops.common.exception.DuplicateResourceException;
import io.pulseops.common.exception.ResourceNotFoundException;
import io.pulseops.ingestion.api.dto.ApiKeySummaryResponse;
import io.pulseops.ingestion.api.dto.ApiKeyVerifyResponse;
import io.pulseops.ingestion.api.dto.CreateApiKeyRequest;
import io.pulseops.ingestion.api.dto.CreateApiKeyResponse;
import io.pulseops.ingestion.domain.ApiKeyEntity;
import io.pulseops.ingestion.repository.ApiKeyRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class ApiKeyService {

    private static final String SERVICE_ACCOUNT_ROLE = "SERVICE_ACCOUNT";

    private final ApiKeyRepository apiKeyRepository;
    private final SecureRandom secureRandom = new SecureRandom();
    private final Clock clock = Clock.systemUTC();

    @Transactional
    public CreateApiKeyResponse createApiKey(CreateApiKeyRequest request, String createdBy) {
        String name = request.name().trim();
        if (apiKeyRepository.existsByName(name)) {
            throw new DuplicateResourceException("API key already exists with name: " + name);
        }

        String prefix = "pk_" + randomHex(5);
        String secretPart = randomHex(24);
        String rawKey = prefix + "." + secretPart;
        String salt = randomHex(16);
        String hash = sha256Hex(salt + ":" + rawKey);

        ApiKeyEntity entity = ApiKeyEntity.create(
                name,
                prefix,
                salt,
                hash,
                SERVICE_ACCOUNT_ROLE,
                createdBy,
                Instant.now(clock)
        );
        apiKeyRepository.save(entity);

        return new CreateApiKeyResponse(
                entity.getId(),
                entity.getName(),
                entity.getKeyPrefix(),
                rawKey,
                entity.getRoles(),
                entity.getCreatedAt()
        );
    }

    @Transactional(readOnly = true)
    public List<ApiKeySummaryResponse> listApiKeys() {
        return apiKeyRepository.findAll().stream()
                .map(k -> new ApiKeySummaryResponse(
                        k.getId(),
                        k.getName(),
                        k.getKeyPrefix(),
                        k.getRoles(),
                        k.isActive(),
                        k.getCreatedBy(),
                        k.getCreatedAt(),
                        k.getRevokedAt()
                ))
                .toList();
    }

    @Transactional
    public void revokeApiKey(UUID id) {
        ApiKeyEntity entity = apiKeyRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("ApiKey", id));
        if (entity.isActive()) {
            entity.revoke(Instant.now(clock));
            apiKeyRepository.save(entity);
        }
    }

    @Transactional(readOnly = true)
    public ApiKeyVerifyResponse verify(String rawKey) {
        if (rawKey == null || rawKey.isBlank()) {
            return new ApiKeyVerifyResponse(false, null, null);
        }
        String trimmed = rawKey.trim();
        int dotIndex = trimmed.indexOf('.');
        if (dotIndex <= 0) {
            return new ApiKeyVerifyResponse(false, null, null);
        }
        String prefix = trimmed.substring(0, dotIndex);
        Optional<ApiKeyEntity> candidate = apiKeyRepository.findByKeyPrefixAndActiveTrue(prefix);
        if (candidate.isEmpty()) {
            return new ApiKeyVerifyResponse(false, null, null);
        }
        ApiKeyEntity entity = candidate.get();
        String expectedHash = sha256Hex(entity.getKeySalt() + ":" + trimmed);
        boolean matches = MessageDigest.isEqual(
                expectedHash.getBytes(StandardCharsets.UTF_8),
                entity.getKeyHash().getBytes(StandardCharsets.UTF_8)
        );
        if (!matches) {
            return new ApiKeyVerifyResponse(false, null, null);
        }
        return new ApiKeyVerifyResponse(true, "api-key:" + entity.getName(), entity.getRoles());
    }

    private String randomHex(int byteLength) {
        byte[] bytes = new byte[byteLength];
        secureRandom.nextBytes(bytes);
        return HexFormat.of().formatHex(bytes);
    }

    private String sha256Hex(String input) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(input.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 algorithm unavailable", ex);
        }
    }
}
