package io.pulseops.ingestion.service;

import io.pulseops.ingestion.api.dto.ApiKeyVerifyResponse;
import io.pulseops.ingestion.domain.ApiKeyEntity;
import io.pulseops.ingestion.repository.ApiKeyRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.HashOperations;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ApiKeyServiceTest {

    @Mock
    private ApiKeyRepository apiKeyRepository;

    @Mock
    private StringRedisTemplate stringRedisTemplate;

    @Mock
    private HashOperations<String, Object, Object> hashOperations;

    private ApiKeyService apiKeyService;

    @BeforeEach
    void setUp() {
        lenient().when(stringRedisTemplate.opsForHash()).thenReturn(hashOperations);
        apiKeyService = new ApiKeyService(apiKeyRepository, stringRedisTemplate);
    }

    @Test
    void usesRedisCacheOnHitAndPopulatesFiveMinuteTtlOnMiss() throws Exception {
        String prefix = "pk_abc12";
        String rawKey = prefix + ".secret123";
        String salt = "somesalt";
        String hash = sha256(salt + ":" + rawKey);
        String cacheKey = apiKeyService.buildCacheKey(prefix);

        // Cache hit avoids DB query
        when(hashOperations.entries(cacheKey)).thenReturn(Map.of(
                "salt", salt,
                "hash", hash,
                "principal", "api-key:prom",
                "roles", "SERVICE_ACCOUNT"
        ));

        ApiKeyVerifyResponse hit = apiKeyService.verify(rawKey);
        assertThat(hit.valid()).isTrue();
        assertThat(hit.principal()).isEqualTo("api-key:prom");
        verify(apiKeyRepository, never()).findByKeyPrefixAndActiveTrue(prefix);

        // Cache miss loads from DB and stores in Redis with 5m TTL
        when(hashOperations.entries(cacheKey)).thenReturn(Map.of());
        ApiKeyEntity entity = ApiKeyEntity.create("prom", prefix, salt, hash, "SERVICE_ACCOUNT", "admin", Instant.now());
        when(apiKeyRepository.findByKeyPrefixAndActiveTrue(prefix)).thenReturn(Optional.of(entity));

        ApiKeyVerifyResponse miss = apiKeyService.verify(rawKey);
        assertThat(miss.valid()).isTrue();
        verify(hashOperations).putAll(eq(cacheKey), anyMap());
        verify(stringRedisTemplate).expire(cacheKey, Duration.ofMinutes(5));
    }

    @Test
    void evictsRedisCacheImmediatelyOnRevoke() {
        ApiKeyEntity entity = ApiKeyEntity.create(
                "prom", "pk_revok", "salt", "hash", "SERVICE_ACCOUNT", "admin", Instant.now());
        UUID id = entity.getId();
        when(apiKeyRepository.findById(id)).thenReturn(Optional.of(entity));

        apiKeyService.revokeApiKey(id);

        verify(stringRedisTemplate).delete(apiKeyService.buildCacheKey("pk_revok"));
    }

    private String sha256(String input) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        return HexFormat.of().formatHex(digest.digest(input.getBytes(StandardCharsets.UTF_8)));
    }
}
