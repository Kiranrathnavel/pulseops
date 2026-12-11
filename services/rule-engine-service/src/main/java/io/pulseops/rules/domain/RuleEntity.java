package io.pulseops.rules.domain;

import io.pulseops.common.domain.IncidentPriority;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

@Entity
@Table(name = "rules")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class RuleEntity {

    @Id
    private UUID id;

    @Column(name = "name", nullable = false, unique = true, length = 150)
    private String name;

    @Column(name = "rank", nullable = false)
    private int rank;

    @Column(name = "scope", nullable = false, length = 64)
    private String scope;

    @Column(name = "source_pattern", length = 128)
    private String sourcePattern;

    @Column(name = "severity_pattern", length = 64)
    private String severityPattern;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "label_conditions", nullable = false, columnDefinition = "jsonb")
    private Map<String, String> labelConditions;

    @Enumerated(EnumType.STRING)
    @Column(name = "priority_mapping", nullable = false, length = 10)
    private IncidentPriority priorityMapping;

    @Column(name = "dedup_window_seconds", nullable = false)
    private int dedupWindowSeconds;

    @Column(name = "escalation_policy_id")
    private UUID escalationPolicyId;

    @Column(name = "active", nullable = false)
    private boolean active;

    @Column(name = "created_by", length = 128)
    private String createdBy;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Version
    @Column(name = "version", nullable = false)
    private long version;

    public static RuleEntity create(
            String name,
            int rank,
            String scope,
            String sourcePattern,
            String severityPattern,
            Map<String, String> labelConditions,
            IncidentPriority priorityMapping,
            int dedupWindowSeconds,
            UUID escalationPolicyId,
            boolean active,
            String createdBy,
            Instant now) {
        RuleEntity rule = new RuleEntity();
        rule.id = UUID.randomUUID();
        rule.name = name;
        rule.rank = rank;
        rule.scope = scope;
        rule.sourcePattern = sourcePattern;
        rule.severityPattern = severityPattern;
        rule.labelConditions = safeImmutableMap(labelConditions);
        rule.priorityMapping = priorityMapping;
        rule.dedupWindowSeconds = dedupWindowSeconds;
        rule.escalationPolicyId = escalationPolicyId;
        rule.active = active;
        rule.createdBy = createdBy;
        rule.createdAt = now;
        rule.updatedAt = now;
        return rule;
    }

    public void update(
            String name,
            int rank,
            String scope,
            String sourcePattern,
            String severityPattern,
            Map<String, String> labelConditions,
            IncidentPriority priorityMapping,
            int dedupWindowSeconds,
            UUID escalationPolicyId,
            boolean active,
            Instant now) {
        this.name = name;
        this.rank = rank;
        this.scope = scope;
        this.sourcePattern = sourcePattern;
        this.severityPattern = severityPattern;
        this.labelConditions = safeImmutableMap(labelConditions);
        this.priorityMapping = priorityMapping;
        this.dedupWindowSeconds = dedupWindowSeconds;
        this.escalationPolicyId = escalationPolicyId;
        this.active = active;
        this.updatedAt = now;
    }

    private static Map<String, String> safeImmutableMap(Map<String, String> source) {
        if (source == null || source.isEmpty()) {
            return Map.of();
        }
        Map<String, String> copy = new LinkedHashMap<>();
        source.forEach((key, value) -> {
            if (key != null && value != null) {
                copy.put(key, value);
            }
        });
        return Collections.unmodifiableMap(copy);
    }
}
