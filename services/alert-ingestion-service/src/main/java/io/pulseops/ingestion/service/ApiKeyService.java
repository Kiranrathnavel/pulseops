package io.pulseops.ingestion.service;

import io.pulseops.common.exception.DuplicateResourceException;
import io.pulseops.common.exception.ResourceNotFoundException;
import io.pulseops.ingestion.api.dto.ApiKeySummaryResponse;
import io.pulseops.ingestion.api.dto.ApiKeyVerifyResponse;
import io.pulseops.ingestion.api.dto.CreateApiKeyRequest;
import io.pulseops.ingestion.api.dto.CreateApiKeyResponse;
import io.pulseops.ingestion.domain.ApiKeyEntity;
import io.pulseops.ingestion.repository.ApiKeyRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Service
@Slf4j
public class ApiKeyService {

    private static final String SERVICE_ACCOUNT_ROLE = "SERVICE_ACCOUNT";
    private static final Duration API_KEY_CACHE_TTL = Duration.ofMinutes(5);

    private final ApiKeyRepository apiKeyRepository;
    private final StringRedisTemplate stringRedisTemplate;
    private final SecureRandom secureRandom = new SecureRandom();
    private final Clock clock = Clock.systemUTC();

    @Autowired
    public ApiKeyService(ApiKeyRepository apiKeyRepository, StringRedisTemplate stringRedisTemplate) {
        this.apiKeyRepository = apiKeyRepository;
        this.stringRedisTemplate = stringRedisTemplate;
    }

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
        String prefix = entity.getKeyPrefix();
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    evictFromCache(prefix);
                }
            });
        } else {
            evictFromCache(prefix);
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
        String cacheKey = buildCacheKey(prefix);

        Optional<ApiKeyVerifyResponse> cachedResult = verifyFromCache(cacheKey, trimmed);
        if (cachedResult.isPresent()) {
            return cachedResult.get();
        }

        Optional<ApiKeyEntity> candidate = apiKeyRepository.findByKeyPrefixAndActiveTrue(prefix);
        if (candidate.isEmpty()) {
            return new ApiKeyVerifyResponse(false, null, null);
        }
        ApiKeyEntity entity = candidate.get();
        if (!matchesHash(entity.getKeySalt(), entity.getKeyHash(), trimmed)) {
            return new ApiKeyVerifyResponse(false, null, null);
        }

        String principal = "api-key:" + entity.getName();
        cacheVerifiedMetadata(cacheKey, entity.getKeySalt(), entity.getKeyHash(), principal, entity.getRoles());
        return new ApiKeyVerifyResponse(true, principal, entity.getRoles());
    }

    String buildCacheKey(String prefix) {
        return "apikey:" + sha256Hex(prefix);
    }

    private Optional<ApiKeyVerifyResponse> verifyFromCache(String cacheKey, String trimmedRawKey) {
        try {
            Map<Object, Object> entries = stringRedisTemplate.opsForHash().entries(cacheKey);
            if (entries == null || entries.isEmpty()) {
                return Optional.empty();
            }
            Object saltObj = entries.get("salt");
            Object hashObj = entries.get("hash");
            Object principalObj = entries.get("principal");
            Object rolesObj = entries.get("roles");
            if (!(saltObj instanceof String salt)
                    || !(hashObj instanceof String hash)
                    || !(principalObj instanceof String principal)
                    || !(rolesObj instanceof String roles)) {
                return Optional.empty();
            }
            boolean matches = matchesHash(salt, hash, trimmedRawKey);
            if (!matches) {
                return Optional.of(new ApiKeyVerifyResponse(false, null, null));
            }
            return Optional.of(new ApiKeyVerifyResponse(true, principal, roles));
        } catch (Exception ex) {
            log.warn("Redis API key cache read failed; falling back to PostgreSQL", ex);
            return Optional.empty();
        }
    }

    private void cacheVerifiedMetadata(String cacheKey, String salt, String hash, String principal, String roles) {
        try {
            stringRedisTemplate.opsForHash().putAll(cacheKey, Map.of(
                    "salt", salt,
                    "hash", hash,
                    "principal", principal,
                    "roles", roles
            ));
            stringRedisTemplate.expire(cacheKey, API_KEY_CACHE_TTL);
        } catch (Exception ex) {
            log.warn("Redis API key cache write failed; continuing without cache", ex);
        }
    }

    private void evictFromCache(String prefix) {
        try {
            stringRedisTemplate.delete(buildCacheKey(prefix));
        } catch (Exception ex) {
            log.warn("Redis API key cache eviction failed for prefix={}", prefix, ex);
        }
    }

    private boolean matchesHash(String salt, String expectedHash, String trimmedRawKey) {
        String actualHash = sha256Hex(salt + ":" + trimmedRawKey);
        return MessageDigest.isEqual(
                actualHash.getBytes(StandardCharsets.UTF_8),
                expectedHash.getBytes(StandardCharsets.UTF_8)
        );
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
