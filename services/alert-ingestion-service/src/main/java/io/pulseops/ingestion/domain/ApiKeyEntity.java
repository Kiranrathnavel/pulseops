package io.pulseops.ingestion.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "api_keys")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ApiKeyEntity {

    @Id
    private UUID id;

    @Column(name = "name", nullable = false, unique = true, length = 100)
    private String name;

    @Column(name = "key_prefix", nullable = false, unique = true, length = 16)
    private String keyPrefix;

    @Column(name = "key_salt", nullable = false, length = 64)
    private String keySalt;

    @Column(name = "key_hash", nullable = false, length = 64)
    private String keyHash;

    @Column(name = "roles", nullable = false, length = 100)
    private String roles;

    @Column(name = "active", nullable = false)
    private boolean active;

    @Column(name = "created_by", nullable = false, length = 128)
    private String createdBy;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "revoked_at")
    private Instant revokedAt;

    public static ApiKeyEntity create(
            String name,
            String keyPrefix,
            String keySalt,
            String keyHash,
            String roles,
            String createdBy,
            Instant now) {
        ApiKeyEntity entity = new ApiKeyEntity();
        entity.id = UUID.randomUUID();
        entity.name = name.trim();
        entity.keyPrefix = keyPrefix;
        entity.keySalt = keySalt;
        entity.keyHash = keyHash;
        entity.roles = roles;
        entity.active = true;
        entity.createdBy = createdBy;
        entity.createdAt = now;
        return entity;
    }

    public void revoke(Instant now) {
        this.active = false;
        this.revokedAt = now;
    }
}
