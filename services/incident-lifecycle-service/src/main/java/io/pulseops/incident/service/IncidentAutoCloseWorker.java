package io.pulseops.incident.service;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;

@Component
@Slf4j
public class IncidentAutoCloseWorker {

    private final IncidentService incidentService;
    private final Duration closeAfter;

    public IncidentAutoCloseWorker(
            IncidentService incidentService,
            @Value("${pulseops.incident.auto-close.after:PT24H}") Duration closeAfter) {
        this.incidentService = incidentService;
        this.closeAfter = closeAfter;
    }

    @Scheduled(fixedDelayString = "${pulseops.incident.auto-close.poll-interval-ms:60000}")
    public void runAutoClose() {
        int closedCount = incidentService.autoCloseResolvedIncidents(closeAfter);
        if (closedCount > 0) {
            log.info("Auto-closed {} resolved incident(s) older than {}", closedCount, closeAfter);
        }
    }
}
