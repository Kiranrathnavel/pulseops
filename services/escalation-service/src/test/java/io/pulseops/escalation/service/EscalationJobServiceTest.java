package io.pulseops.escalation.service;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import io.pulseops.common.domain.IncidentPriority;
import io.pulseops.common.domain.IncidentStatus;
import io.pulseops.common.events.IncidentStateChangedEvent;
import io.pulseops.common.events.KafkaTopics;
import io.pulseops.common.outbox.OutboxEventWriter;
import io.pulseops.escalation.domain.EscalationJobEntity;
import io.pulseops.escalation.domain.EscalationJobStatus;
import io.pulseops.escalation.domain.EscalationPolicyEntity;
import io.pulseops.escalation.domain.OncallUserEntity;
import io.pulseops.escalation.domain.TeamMemberEntity;
import io.pulseops.escalation.repository.EscalationJobRepository;
import io.pulseops.escalation.repository.EscalationPolicyRepository;
import io.pulseops.escalation.repository.OncallUserRepository;
import io.pulseops.escalation.repository.ProcessedEventRepository;
import io.pulseops.escalation.repository.TeamMemberRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class EscalationJobServiceTest {

    @Mock
    private EscalationJobRepository jobRepository;

    @Mock
    private EscalationPolicyRepository policyRepository;

    @Mock
    private OncallUserRepository userRepository;

    @Mock
    private TeamMemberRepository teamMemberRepository;

    @Mock
    private ProcessedEventRepository processedEventRepository;

    @Mock
    private OutboxEventWriter outboxEventWriter;

    private SimpleMeterRegistry meterRegistry;
    private EscalationJobService service;
    private final Instant fixedNow = Instant.parse("2026-11-28T12:00:00Z");

    @BeforeEach
    void setUp() {
        meterRegistry = new SimpleMeterRegistry();
        service = new EscalationJobService(
                jobRepository,
                policyRepository,
                userRepository,
                teamMemberRepository,
                processedEventRepository,
                outboxEventWriter,
                30,
                meterRegistry,
                Clock.fixed(fixedNow, ZoneOffset.UTC)
        );
    }

    @Test
    void cancelsPendingJobAndEmitsCancellationEventOnIncidentAck() {
        UUID incidentId = UUID.randomUUID();
        EscalationJobEntity job = EscalationJobEntity.scheduleTier2(
                incidentId, "HighError", IncidentPriority.P1, UUID.randomUUID(), fixedNow.plusSeconds(60), fixedNow);

        when(processedEventRepository.existsById("state-ack-1")).thenReturn(false);
        when(jobRepository.findByIncidentIdAndStatusIn(eq(incidentId), anyCollection())).thenReturn(List.of(job));

        IncidentStateChangedEvent stateChanged = new IncidentStateChangedEvent(
                incidentId, "HighError", IncidentPriority.P1,
                IncidentStatus.FIRING, IncidentStatus.ACKNOWLEDGED,
                "operator@pulseops.io", fixedNow, "Acked"
        );

        service.handleIncidentStateChanged("state-ack-1", "trace-1", stateChanged);

        assertThat(job.getStatus()).isEqualTo(EscalationJobStatus.CANCELLED);
        verify(jobRepository).saveAll(List.of(job));
        verify(outboxEventWriter).enqueue(any(), any(), any(), eq(KafkaTopics.ESCALATION_CANCELLED), eq(incidentId.toString()), any());
    }

    @Test
    void triggersTier2ThenAdvancesToTier3BeforeCompleting() {
        OncallUserEntity tier2 = OncallUserEntity.create("tier2", "t2@pulseops.io", "Tier 2", null, fixedNow);
        OncallUserEntity tier3 = OncallUserEntity.create("tier3", "t3@pulseops.io", "Tier 3", null, fixedNow);
        EscalationPolicyEntity policy = EscalationPolicyEntity.create(
                "prod-policy", null, 30, 45, tier2.getId(), tier3.getId(), true, true, fixedNow);
        EscalationJobEntity job = EscalationJobEntity.scheduleTier2(
                UUID.randomUUID(), "DbDown", IncidentPriority.P1, policy.getId(), fixedNow, fixedNow);
        job.claimLease("worker-1", fixedNow.plusSeconds(30), fixedNow);

        when(jobRepository.findById(job.getId())).thenReturn(Optional.of(job));
        when(policyRepository.findById(policy.getId())).thenReturn(Optional.of(policy));
        when(userRepository.findById(tier2.getId())).thenReturn(Optional.of(tier2));
        when(userRepository.findById(tier3.getId())).thenReturn(Optional.of(tier3));
        when(outboxEventWriter.currentTraceIdOrFallback(anyString())).thenAnswer(inv -> inv.getArgument(0));

        service.executeClaimedJob(job.getId(), "worker-1");

        assertThat(job.getTier()).isEqualTo(3);
        assertThat(job.getStatus()).isEqualTo(EscalationJobStatus.PENDING);
        verify(outboxEventWriter).enqueue(any(), any(), any(), eq(KafkaTopics.ESCALATION_TRIGGERED), eq(job.getIncidentId().toString()), any());
        assertThat(meterRegistry.get("pulseops.escalation.triggered.total")
                .tag("tier", "2")
                .counter()
                .count()).isEqualTo(1.0);

        job.claimLease("worker-1", fixedNow.plusSeconds(60), fixedNow);
        service.executeClaimedJob(job.getId(), "worker-1");

        assertThat(job.getStatus()).isEqualTo(EscalationJobStatus.COMPLETED);
        assertThat(meterRegistry.get("pulseops.escalation.triggered.total")
                .tag("tier", "3")
                .counter()
                .count()).isEqualTo(1.0);
    }

    @Test
    void fallsBackToTeamMemberAtCurrentTierWhenExplicitPolicyUserIsUnset() {
        UUID teamId = UUID.randomUUID();
        OncallUserEntity teamTier2 = OncallUserEntity.create("team-t2", "team-t2@pulseops.io", "Team T2", null, fixedNow);
        EscalationPolicyEntity policy = EscalationPolicyEntity.create(
                "team-default-policy", teamId, 30, 45, null, null, false, true, fixedNow);
        EscalationJobEntity job = EscalationJobEntity.scheduleTier2(
                UUID.randomUUID(), "Api5xx", IncidentPriority.P1, policy.getId(), fixedNow, fixedNow);
        job.claimLease("worker-1", fixedNow.plusSeconds(30), fixedNow);

        when(jobRepository.findById(job.getId())).thenReturn(Optional.of(job));
        when(policyRepository.findById(policy.getId())).thenReturn(Optional.of(policy));
        when(teamMemberRepository.findByIdTeamIdOrderByTierOrderAsc(teamId))
                .thenReturn(List.of(TeamMemberEntity.of(teamId, teamTier2.getId(), 2)));
        when(userRepository.findById(teamTier2.getId())).thenReturn(Optional.of(teamTier2));
        when(outboxEventWriter.currentTraceIdOrFallback(anyString())).thenAnswer(inv -> inv.getArgument(0));

        service.executeClaimedJob(job.getId(), "worker-1");

        verify(userRepository).findById(teamTier2.getId());
        assertThat(job.getStatus()).isEqualTo(EscalationJobStatus.COMPLETED);
    }
}
