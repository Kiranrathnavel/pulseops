package io.pulseops.escalation.service;

import io.pulseops.common.exception.DuplicateResourceException;
import io.pulseops.common.exception.ResourceNotFoundException;
import io.pulseops.escalation.api.dto.DirectoryDtos.AddTeamMemberRequest;
import io.pulseops.escalation.api.dto.DirectoryDtos.CreateTeamRequest;
import io.pulseops.escalation.api.dto.DirectoryDtos.CreateUserRequest;
import io.pulseops.escalation.api.dto.DirectoryDtos.TeamMemberResponse;
import io.pulseops.escalation.api.dto.DirectoryDtos.TeamResponse;
import io.pulseops.escalation.api.dto.DirectoryDtos.UserResponse;
import io.pulseops.escalation.api.dto.PolicyDtos.PolicyResponse;
import io.pulseops.escalation.api.dto.PolicyDtos.PolicyUpsertRequest;
import io.pulseops.escalation.domain.EscalationPolicyEntity;
import io.pulseops.escalation.domain.OncallUserEntity;
import io.pulseops.escalation.domain.TeamEntity;
import io.pulseops.escalation.domain.TeamMemberEntity;
import io.pulseops.escalation.repository.EscalationPolicyRepository;
import io.pulseops.escalation.repository.OncallUserRepository;
import io.pulseops.escalation.repository.TeamMemberRepository;
import io.pulseops.escalation.repository.TeamRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.net.URI;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class DirectoryService {

    private static final int DEFAULT_WAIT_SECONDS = 300;
    private static final Set<String> BLOCKED_METADATA_HOSTS = Set.of(
            "169.254.169.254",
            "metadata.google.internal",
            "metadata.goog"
    );

    private final OncallUserRepository userRepository;
    private final TeamRepository teamRepository;
    private final TeamMemberRepository teamMemberRepository;
    private final EscalationPolicyRepository policyRepository;
    private final Clock clock = Clock.systemUTC();

    @Transactional
    public UserResponse createUser(CreateUserRequest request) {
        String username = request.username().trim();
        if (userRepository.existsByUsername(username)) {
            throw new DuplicateResourceException("User already exists with username: " + username);
        }
        Instant now = Instant.now(clock);
        OncallUserEntity saved = userRepository.save(OncallUserEntity.create(
                username,
                request.email().trim(),
                request.displayName().trim(),
                validateWebhookUrl(request.slackWebhookUrl()),
                now
        ));
        return toUserResponse(saved);
    }

    @Transactional(readOnly = true)
    public List<UserResponse> listUsers() {
        return userRepository.findAll().stream().map(this::toUserResponse).toList();
    }

    @Transactional
    public TeamResponse createTeam(CreateTeamRequest request) {
        String name = request.name().trim();
        if (teamRepository.existsByName(name)) {
            throw new DuplicateResourceException("Team already exists with name: " + name);
        }
        TeamEntity saved = teamRepository.save(TeamEntity.create(
                name, normalizeOptional(request.description()), Instant.now(clock)));
        return toTeamResponse(saved);
    }

    @Transactional(readOnly = true)
    public List<TeamResponse> listTeams() {
        return teamRepository.findAll().stream().map(this::toTeamResponse).toList();
    }

    @Transactional
    public TeamResponse addTeamMember(UUID teamId, AddTeamMemberRequest request) {
        TeamEntity team = teamRepository.findById(teamId)
                .orElseThrow(() -> new ResourceNotFoundException("Team", teamId));
        if (request.userId() == null) {
            throw new IllegalArgumentException("user_id is required");
        }
        userRepository.findById(request.userId())
                .orElseThrow(() -> new ResourceNotFoundException("User", request.userId()));
        int tierOrder = request.tierOrder() > 0 ? request.tierOrder() : 1;
        teamMemberRepository.save(TeamMemberEntity.of(teamId, request.userId(), tierOrder));
        return toTeamResponse(team);
    }

    @Transactional
    public PolicyResponse createPolicy(PolicyUpsertRequest request) {
        String name = request.name().trim();
        if (policyRepository.existsByName(name)) {
            throw new DuplicateResourceException("Escalation policy already exists with name: " + name);
        }
        boolean isDefault = Boolean.TRUE.equals(request.isDefault());
        if (isDefault && policyRepository.existsByDefaultPolicyTrue()) {
            throw new DuplicateResourceException("A default escalation policy already exists");
        }
        validateReferences(request.teamId(), request.tier2UserId(), request.tier3UserId());

        Instant now = Instant.now(clock);
        EscalationPolicyEntity saved = policyRepository.save(EscalationPolicyEntity.create(
                name,
                request.teamId(),
                request.tier1WaitSeconds() != null ? request.tier1WaitSeconds() : DEFAULT_WAIT_SECONDS,
                request.tier2WaitSeconds() != null ? request.tier2WaitSeconds() : DEFAULT_WAIT_SECONDS,
                request.tier2UserId(),
                request.tier3UserId(),
                isDefault,
                request.active() == null || request.active(),
                now
        ));
        return toPolicyResponse(saved);
    }

    @Transactional
    public PolicyResponse updatePolicy(UUID policyId, PolicyUpsertRequest request) {
        EscalationPolicyEntity entity = policyRepository.findById(policyId)
                .orElseThrow(() -> new ResourceNotFoundException("EscalationPolicy", policyId));
        String name = request.name().trim();
        if (policyRepository.existsByNameAndIdNot(name, policyId)) {
            throw new DuplicateResourceException("Escalation policy already exists with name: " + name);
        }
        boolean isDefault = Boolean.TRUE.equals(request.isDefault());
        if (isDefault && policyRepository.existsByDefaultPolicyTrueAndIdNot(policyId)) {
            throw new DuplicateResourceException("A default escalation policy already exists");
        }
        validateReferences(request.teamId(), request.tier2UserId(), request.tier3UserId());

        entity.update(
                name,
                request.teamId(),
                request.tier1WaitSeconds() != null ? request.tier1WaitSeconds() : DEFAULT_WAIT_SECONDS,
                request.tier2WaitSeconds() != null ? request.tier2WaitSeconds() : DEFAULT_WAIT_SECONDS,
                request.tier2UserId(),
                request.tier3UserId(),
                isDefault,
                request.active() == null || request.active(),
                Instant.now(clock)
        );
        return toPolicyResponse(policyRepository.save(entity));
    }

    @Transactional(readOnly = true)
    public List<PolicyResponse> listPolicies() {
        return policyRepository.findAll().stream().map(this::toPolicyResponse).toList();
    }

    @Transactional(readOnly = true)
    public PolicyResponse getPolicy(UUID id) {
        return policyRepository.findById(id)
                .map(this::toPolicyResponse)
                .orElseThrow(() -> new ResourceNotFoundException("EscalationPolicy", id));
    }

    @Transactional
    public void deletePolicy(UUID id) {
        EscalationPolicyEntity entity = policyRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("EscalationPolicy", id));
        policyRepository.delete(entity);
    }

    private void validateReferences(UUID teamId, UUID tier2UserId, UUID tier3UserId) {
        if (teamId != null && !teamRepository.existsById(teamId)) {
            throw new ResourceNotFoundException("Team", teamId);
        }
        if (tier2UserId != null && !userRepository.existsById(tier2UserId)) {
            throw new ResourceNotFoundException("User", tier2UserId);
        }
        if (tier3UserId != null && !userRepository.existsById(tier3UserId)) {
            throw new ResourceNotFoundException("User", tier3UserId);
        }
    }

    private String validateWebhookUrl(String raw) {
        String normalized = normalizeOptional(raw);
        if (normalized == null) {
            return null;
        }
        URI uri = URI.create(normalized);
        String scheme = uri.getScheme();
        if (scheme == null || (!"https".equalsIgnoreCase(scheme) && !"http".equalsIgnoreCase(scheme))) {
            throw new IllegalArgumentException("slack_webhook_url must use http or https scheme");
        }
        String host = uri.getHost();
        if (host == null || BLOCKED_METADATA_HOSTS.contains(host.toLowerCase())) {
            throw new IllegalArgumentException("Invalid or blocked slack_webhook_url host");
        }
        return normalized;
    }

    private String normalizeOptional(String raw) {
        return (raw == null || raw.isBlank()) ? null : raw.trim();
    }

    private UserResponse toUserResponse(OncallUserEntity user) {
        return new UserResponse(
                user.getId(), user.getUsername(), user.getEmail(),
                user.getDisplayName(), user.getSlackWebhookUrl(), user.isActive(), user.getCreatedAt()
        );
    }

    private TeamResponse toTeamResponse(TeamEntity team) {
        List<TeamMemberResponse> members = teamMemberRepository
                .findByIdTeamIdOrderByTierOrderAsc(team.getId())
                .stream()
                .map(tm -> {
                    OncallUserEntity user = userRepository.findById(tm.getId().getUserId()).orElse(null);
                    return new TeamMemberResponse(
                            tm.getId().getUserId(),
                            user != null ? user.getUsername() : null,
                            user != null ? user.getEmail() : null,
                            tm.getTierOrder()
                    );
                })
                .toList();
        return new TeamResponse(team.getId(), team.getName(), team.getDescription(), members, team.getCreatedAt());
    }

    private PolicyResponse toPolicyResponse(EscalationPolicyEntity policy) {
        return new PolicyResponse(
                policy.getId(),
                policy.getName(),
                policy.getTeamId(),
                policy.getTier1WaitSeconds(),
                policy.getTier2WaitSeconds(),
                policy.getTier2UserId(),
                policy.getTier3UserId(),
                policy.isDefaultPolicy(),
                policy.isActive(),
                policy.getCreatedAt(),
                policy.getUpdatedAt()
        );
    }
}
