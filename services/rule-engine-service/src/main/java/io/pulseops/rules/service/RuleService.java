package io.pulseops.rules.service;

import io.pulseops.common.exception.DuplicateResourceException;
import io.pulseops.common.exception.ResourceNotFoundException;
import io.pulseops.rules.api.dto.RuleListCache;
import io.pulseops.rules.api.dto.RuleResponse;
import io.pulseops.rules.api.dto.RuleUpsertRequest;
import io.pulseops.rules.config.CacheConfig;
import io.pulseops.rules.domain.RuleEntity;
import io.pulseops.rules.repository.RuleRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class RuleService {

    private static final String DEFAULT_SCOPE = "default";
    private static final int DEFAULT_DEDUP_SECONDS = 300;

    private final RuleRepository ruleRepository;
    private final Clock clock = Clock.systemUTC();

    @Transactional(readOnly = true)
    @Cacheable(cacheNames = CacheConfig.RULE_LIST_CACHE, key = "'all'")
    public RuleListCache listRules() {
        List<RuleResponse> rules = ruleRepository.findAllByOrderByRankAscCreatedAtAsc().stream()
                .map(this::toResponse)
                .toList();
        return new RuleListCache(rules);
    }

    @Transactional(readOnly = true)
    @Cacheable(cacheNames = CacheConfig.RULE_LIST_CACHE, key = "'active'")
    public RuleListCache getActiveRules() {
        List<RuleResponse> rules = ruleRepository.findByActiveTrueOrderByRankAscCreatedAtAsc().stream()
                .map(this::toResponse)
                .toList();
        return new RuleListCache(rules);
    }

    @Transactional(readOnly = true)
    public RuleResponse getRule(UUID id) {
        return ruleRepository.findById(id)
                .map(this::toResponse)
                .orElseThrow(() -> new ResourceNotFoundException("Rule", id));
    }

    @Transactional
    @CacheEvict(cacheNames = CacheConfig.RULE_LIST_CACHE, allEntries = true)
    public RuleResponse createRule(RuleUpsertRequest request, String createdBy) {
        String name = request.name().trim();
        String scope = normalizeScope(request.scope());
        boolean active = request.active() == null || request.active();

        if (ruleRepository.existsByName(name)) {
            throw new DuplicateResourceException("Rule already exists with name: " + name);
        }
        if (active && ruleRepository.existsByScopeAndRankAndActiveTrue(scope, request.rank())) {
            throw new DuplicateResourceException(
                    "Active rule already exists for scope '" + scope + "' with rank " + request.rank());
        }

        Instant now = Instant.now(clock);
        RuleEntity saved = ruleRepository.save(RuleEntity.create(
                name,
                request.rank(),
                scope,
                normalizeOptional(request.sourcePattern()),
                normalizeOptional(request.severityPattern()),
                request.labelConditions() == null ? Map.of() : request.labelConditions(),
                request.priorityMapping(),
                request.dedupWindowSeconds() == null ? DEFAULT_DEDUP_SECONDS : request.dedupWindowSeconds(),
                request.escalationPolicyId(),
                active,
                createdBy,
                now
        ));
        return toResponse(saved);
    }

    @Transactional
    @CacheEvict(cacheNames = CacheConfig.RULE_LIST_CACHE, allEntries = true)
    public RuleResponse updateRule(UUID id, RuleUpsertRequest request) {
        RuleEntity entity = ruleRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Rule", id));

        String name = request.name().trim();
        String scope = normalizeScope(request.scope());
        boolean active = request.active() == null || request.active();

        if (ruleRepository.existsByNameAndIdNot(name, id)) {
            throw new DuplicateResourceException("Rule already exists with name: " + name);
        }
        if (active && ruleRepository.existsByScopeAndRankAndActiveTrueAndIdNot(scope, request.rank(), id)) {
            throw new DuplicateResourceException(
                    "Active rule already exists for scope '" + scope + "' with rank " + request.rank());
        }

        entity.update(
                name,
                request.rank(),
                scope,
                normalizeOptional(request.sourcePattern()),
                normalizeOptional(request.severityPattern()),
                request.labelConditions() == null ? Map.of() : request.labelConditions(),
                request.priorityMapping(),
                request.dedupWindowSeconds() == null ? DEFAULT_DEDUP_SECONDS : request.dedupWindowSeconds(),
                request.escalationPolicyId(),
                active,
                Instant.now(clock)
        );
        return toResponse(ruleRepository.save(entity));
    }

    @Transactional
    @CacheEvict(cacheNames = CacheConfig.RULE_LIST_CACHE, allEntries = true)
    public void deleteRule(UUID id) {
        RuleEntity entity = ruleRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Rule", id));
        ruleRepository.delete(entity);
    }

    private String normalizeScope(String scope) {
        return (scope == null || scope.isBlank()) ? DEFAULT_SCOPE : scope.trim();
    }

    private String normalizeOptional(String raw) {
        return (raw == null || raw.isBlank()) ? null : raw.trim();
    }

    private RuleResponse toResponse(RuleEntity entity) {
        return new RuleResponse(
                entity.getId(),
                entity.getName(),
                entity.getRank(),
                entity.getScope(),
                entity.getSourcePattern(),
                entity.getSeverityPattern(),
                entity.getLabelConditions() == null ? Map.of() : entity.getLabelConditions(),
                entity.getPriorityMapping(),
                entity.getDedupWindowSeconds(),
                entity.getEscalationPolicyId(),
                entity.isActive(),
                entity.getCreatedBy(),
                entity.getCreatedAt(),
                entity.getUpdatedAt(),
                entity.getVersion()
        );
    }
}
