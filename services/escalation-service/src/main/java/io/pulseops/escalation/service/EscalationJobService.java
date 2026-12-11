package io.pulseops.escalation.service;

import io.pulseops.common.domain.IncidentStatus;
import io.pulseops.common.events.EscalationCancelledEvent;
import io.pulseops.common.events.EscalationTriggeredEvent;
import io.pulseops.common.events.EventEnvelope;
import io.pulseops.common.events.IncidentCreatedEvent;
import io.pulseops.common.events.IncidentStateChangedEvent;
import io.pulseops.common.events.KafkaTopics;
import io.pulseops.common.outbox.OutboxEventWriter;
import io.pulseops.escalation.api.dto.PolicyDtos.EscalationJobResponse;
import io.pulseops.escalation.domain.EscalationJobEntity;
import io.pulseops.escalation.domain.EscalationJobStatus;
import io.pulseops.escalation.domain.EscalationPolicyEntity;
import io.pulseops.escalation.domain.OncallUserEntity;
import io.pulseops.escalation.domain.ProcessedEventEntity;
import io.pulseops.escalation.domain.TeamMemberEntity;
import io.pulseops.escalation.repository.EscalationJobRepository;
import io.pulseops.escalation.repository.EscalationPolicyRepository;
import io.pulseops.escalation.repository.OncallUserRepository;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import io.pulseops.escalation.repository.ProcessedEventRepository;
import io.pulseops.escalation.repository.TeamMemberRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

@Service
@Slf4j
public class EscalationJobService {

    private static final Set<EscalationJobStatus> ACTIVE_STATUSES =
            EnumSet.of(EscalationJobStatus.PENDING, EscalationJobStatus.IN_PROGRESS);

    private final EscalationJobRepository jobRepository;
    private final EscalationPolicyRepository policyRepository;
    private final OncallUserRepository userRepository;
    @Nullable
    private final TeamMemberRepository teamMemberRepository;
    private final ProcessedEventRepository processedEventRepository;
    private final OutboxEventWriter outboxEventWriter;
    private final int leaseSeconds;
    private final MeterRegistry meterRegistry;
    private final Clock clock;

    @Autowired
    public EscalationJobService(
            EscalationJobRepository jobRepository,
            EscalationPolicyRepository policyRepository,
            OncallUserRepository userRepository,
            ObjectProvider<TeamMemberRepository> teamMemberRepositoryProvider,
            ProcessedEventRepository processedEventRepository,
            OutboxEventWriter outboxEventWriter,
            @Value("${pulseops.escalation.lease-seconds:30}") int leaseSeconds,
            ObjectProvider<MeterRegistry> meterRegistryProvider) {
        this(
                jobRepository,
                policyRepository,
                userRepository,
                teamMemberRepositoryProvider.getIfAvailable(),
                processedEventRepository,
                outboxEventWriter,
                leaseSeconds,
                meterRegistryProvider.getIfAvailable(SimpleMeterRegistry::new),
                Clock.systemUTC()
        );
    }

    EscalationJobService(
            EscalationJobRepository jobRepository,
            EscalationPolicyRepository policyRepository,
            OncallUserRepository userRepository,
            ProcessedEventRepository processedEventRepository,
            OutboxEventWriter outboxEventWriter,
            int leaseSeconds,
            Clock clock) {
        this(
                jobRepository,
                policyRepository,
                userRepository,
                null,
                processedEventRepository,
                outboxEventWriter,
                leaseSeconds,
                new SimpleMeterRegistry(),
                clock
        );
    }

    EscalationJobService(
            EscalationJobRepository jobRepository,
            EscalationPolicyRepository policyRepository,
            OncallUserRepository userRepository,
            ProcessedEventRepository processedEventRepository,
            OutboxEventWriter outboxEventWriter,
            int leaseSeconds,
            MeterRegistry meterRegistry,
            Clock clock) {
        this(
                jobRepository,
                policyRepository,
                userRepository,
                null,
                processedEventRepository,
                outboxEventWriter,
                leaseSeconds,
                meterRegistry,
                clock
        );
    }

    EscalationJobService(
            EscalationJobRepository jobRepository,
            EscalationPolicyRepository policyRepository,
            OncallUserRepository userRepository,
            @Nullable TeamMemberRepository teamMemberRepository,
            ProcessedEventRepository processedEventRepository,
            OutboxEventWriter outboxEventWriter,
            int leaseSeconds,
            MeterRegistry meterRegistry,
            Clock clock) {
        this.jobRepository = jobRepository;
        this.policyRepository = policyRepository;
        this.userRepository = userRepository;
        this.teamMemberRepository = teamMemberRepository;
        this.processedEventRepository = processedEventRepository;
        this.outboxEventWriter = outboxEventWriter;
        this.leaseSeconds = Math.max(leaseSeconds, 1);
        this.meterRegistry = meterRegistry;
        this.clock = clock;
    }

    @Transactional
    public void scheduleOnIncidentCreated(String envelopeEventId, IncidentCreatedEvent event) {
        if (processedEventRepository.existsById(envelopeEventId)) {
            log.info("Skipping already processed {} event_id={}", KafkaTopics.INCIDENT_CREATED, envelopeEventId);
            return;
        }

        Instant now = Instant.now(clock);
        if (jobRepository.existsByIncidentIdAndStatusIn(event.incidentId(), ACTIVE_STATUSES)) {
            processedEventRepository.save(ProcessedEventEntity.record(envelopeEventId, KafkaTopics.INCIDENT_CREATED, now));
            return;
        }

        Optional<EscalationPolicyEntity> policyOpt = resolvePolicy(event.escalationPolicyId());
        if (policyOpt.isEmpty()) {
            log.info("No active escalation policy found for incident_id={}", event.incidentId());
            processedEventRepository.save(ProcessedEventEntity.record(envelopeEventId, KafkaTopics.INCIDENT_CREATED, now));
            return;
        }

        EscalationPolicyEntity policy = policyOpt.get();
        Instant nextEscalationAt = now.plusSeconds(policy.getTier1WaitSeconds());
        EscalationJobEntity job = EscalationJobEntity.scheduleTier2(
                event.incidentId(),
                event.title(),
                event.priority(),
                policy.getId(),
                nextEscalationAt,
                now
        );
        jobRepository.save(job);
        processedEventRepository.save(ProcessedEventEntity.record(envelopeEventId, KafkaTopics.INCIDENT_CREATED, now));
    }

    @Transactional
    public void handleIncidentStateChanged(String envelopeEventId, String traceId, IncidentStateChangedEvent event) {
        if (processedEventRepository.existsById(envelopeEventId)) {
            log.info("Skipping already processed {} event_id={}", KafkaTopics.INCIDENT_STATE_CHANGED, envelopeEventId);
            return;
        }

        Instant now = Instant.now(clock);
        if (event.newStatus() == IncidentStatus.ACKNOWLEDGED
                || event.newStatus() == IncidentStatus.RESOLVED
                || event.newStatus() == IncidentStatus.CLOSED) {
            List<EscalationJobEntity> activeJobs = jobRepository.findByIncidentIdAndStatusIn(event.incidentId(), ACTIVE_STATUSES);
            if (!activeJobs.isEmpty()) {
                for (EscalationJobEntity job : activeJobs) {
                    job.cancel(now);
                }
                jobRepository.saveAll(activeJobs);

                EscalationCancelledEvent cancelledEvent = new EscalationCancelledEvent(
                        event.incidentId(),
                        activeJobs.size(),
                        "Incident transitioned to " + event.newStatus(),
                        now
                );
                outboxEventWriter.enqueue(
                        "Escalation",
                        event.incidentId().toString(),
                        EscalationCancelledEvent.EVENT_TYPE,
                        KafkaTopics.ESCALATION_CANCELLED,
                        event.incidentId().toString(),
                        EventEnvelope.of(
                                UUID.randomUUID().toString(),
                                EscalationCancelledEvent.EVENT_TYPE,
                                now,
                                now,
                                traceId != null ? traceId : UUID.randomUUID().toString(),
                                cancelledEvent
                        )
                );
            }
        }
        processedEventRepository.save(ProcessedEventEntity.record(envelopeEventId, KafkaTopics.INCIDENT_STATE_CHANGED, now));
    }

    @Transactional
    public List<UUID> claimDueJobs(String workerId, int batchSize) {
        Instant now = Instant.now(clock);
        List<UUID> dueIds = jobRepository.lockDueJobIds(now, batchSize);
        if (dueIds.isEmpty()) {
            return List.of();
        }
        Instant leaseUntil = now.plusSeconds(leaseSeconds);
        List<EscalationJobEntity> claimed = jobRepository.findAllById(dueIds);
        for (EscalationJobEntity job : claimed) {
            job.claimLease(workerId, leaseUntil, now);
        }
        jobRepository.saveAll(claimed);
        return claimed.stream().map(EscalationJobEntity::getId).toList();
    }

    @Transactional
    public void executeClaimedJob(UUID jobId, String workerId) {
        EscalationJobEntity job = jobRepository.findById(jobId).orElse(null);
        Instant now = Instant.now(clock);
        if (job == null
                || job.getStatus() != EscalationJobStatus.IN_PROGRESS
                || !workerId.equals(job.getLeaseOwner())
                || job.getLeaseUntil() == null
                || !job.getLeaseUntil().isAfter(now)) {
            return;
        }
        EscalationPolicyEntity policy = policyRepository.findById(job.getPolicyId()).orElse(null);
        if (policy == null || !policy.isActive()) {
            job.cancel(now);
            jobRepository.save(job);
            return;
        }

        int currentTier = job.getTier();
        IncidentStatus targetStatus = currentTier == 2 ? IncidentStatus.ESCALATED : IncidentStatus.CRITICAL;
        UUID targetUserId = resolveTargetUserId(policy, currentTier);
        OncallUserEntity recipient = targetUserId != null ? userRepository.findById(targetUserId).orElse(null) : null;

        EscalationTriggeredEvent triggeredEvent = new EscalationTriggeredEvent(
                job.getId(),
                job.getIncidentId(),
                job.getIncidentTitle(),
                job.getPriority(),
                currentTier,
                targetStatus,
                policy.getId(),
                policy.getTeamId(),
                recipient != null ? recipient.getEmail() : null,
                recipient != null ? recipient.getSlackWebhookUrl() : null,
                now
        );
        outboxEventWriter.enqueue(
                "EscalationJob",
                job.getId().toString(),
                EscalationTriggeredEvent.EVENT_TYPE,
                KafkaTopics.ESCALATION_TRIGGERED,
                job.getIncidentId().toString(),
                EventEnvelope.of(
                        UUID.randomUUID().toString(),
                        EscalationTriggeredEvent.EVENT_TYPE,
                        now,
                        now,
                        outboxEventWriter.currentTraceIdOrFallback(UUID.randomUUID().toString()),
                        triggeredEvent
                )
        );
        Counter.builder("pulseops.escalation.triggered.total")
                .description("Total escalation triggers fired by tier")
                .tag("tier", String.valueOf(currentTier))
                .register(meterRegistry)
                .increment();

        if (currentTier == 2 && resolveTargetUserId(policy, 3) != null) {
            job.advanceToTier3(now.plusSeconds(policy.getTier2WaitSeconds()), now);
        } else {
            job.markCompleted(now);
        }
        jobRepository.save(job);
    }

    @Transactional(readOnly = true)
    public List<EscalationJobResponse> listJobs(UUID incidentId) {
        List<EscalationJobEntity> jobs = incidentId != null
                ? jobRepository.findByIncidentIdOrderByCreatedAtDesc(incidentId)
                : jobRepository.findAll();
        return jobs.stream()
                .map(job -> new EscalationJobResponse(
                        job.getId(),
                        job.getIncidentId(),
                        job.getIncidentTitle(),
                        job.getPriority(),
                        job.getPolicyId(),
                        job.getTier(),
                        job.getNextEscalationAt(),
                        job.getStatus(),
                        job.getLeaseOwner(),
                        job.getLeaseUntil(),
                        job.getLastTriggeredAt(),
                        job.getCompletedAt()
                ))
                .toList();
    }

    private UUID resolveTargetUserId(EscalationPolicyEntity policy, int currentTier) {
        UUID explicitUserId = currentTier == 2 ? policy.getTier2UserId() : policy.getTier3UserId();
        if (explicitUserId != null) {
            return explicitUserId;
        }
        if (policy.getTeamId() == null || teamMemberRepository == null) {
            return null;
        }
        return teamMemberRepository.findByIdTeamIdOrderByTierOrderAsc(policy.getTeamId()).stream()
                .filter(member -> member.getTierOrder() == currentTier)
                .map(member -> member.getId().getUserId())
                .findFirst()
                .orElse(null);
    }

    private Optional<EscalationPolicyEntity> resolvePolicy(UUID explicitPolicyId) {
        if (explicitPolicyId != null) {
            Optional<EscalationPolicyEntity> explicit = policyRepository.findById(explicitPolicyId)
                    .filter(EscalationPolicyEntity::isActive);
            if (explicit.isPresent()) {
                return explicit;
            }
        }
        return policyRepository.findFirstByDefaultPolicyTrueAndActiveTrue();
    }
}
