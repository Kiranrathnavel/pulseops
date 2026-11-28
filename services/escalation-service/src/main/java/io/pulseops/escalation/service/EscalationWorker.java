package io.pulseops.escalation.service;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.UUID;

@Component
@Slf4j
public class EscalationWorker {

    private final EscalationJobService jobService;
    private final int batchSize;
    private final String workerId = "esc-worker-" + UUID.randomUUID().toString().substring(0, 8);

    public EscalationWorker(
            EscalationJobService jobService,
            @Value("${pulseops.escalation.batch-size:20}") int batchSize) {
        this.jobService = jobService;
        this.batchSize = Math.max(batchSize, 1);
    }

    @Scheduled(fixedDelayString = "${pulseops.escalation.poll-interval-ms:5000}")
    public void pollAndEscalate() {
        List<UUID> claimedJobIds = jobService.claimDueJobs(workerId, batchSize);
        for (UUID jobId : claimedJobIds) {
            try {
                jobService.executeClaimedJob(jobId, workerId);
            } catch (Exception ex) {
                log.error("Failed executing claimed escalation job_id={} worker_id={}", jobId, workerId, ex);
            }
        }
    }
}
