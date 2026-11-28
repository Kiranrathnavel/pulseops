package io.pulseops.audit.api;

import io.pulseops.audit.api.dto.AuditEventResponse;
import io.pulseops.audit.service.AuditLedgerService;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/audit")
@RequiredArgsConstructor
public class AuditController {

    private final AuditLedgerService auditLedgerService;

    @GetMapping("/events")
    @PreAuthorize("hasAnyRole('ADMIN', 'OPERATOR', 'VIEWER')")
    public Page<AuditEventResponse> listEvents(
            @RequestParam(required = false) String topic,
            @RequestParam(name = "event_type", required = false) String eventType,
            @RequestParam(name = "incident_id", required = false) UUID incidentId,
            @PageableDefault(size = 50, sort = "recordedAt", direction = Sort.Direction.DESC) Pageable pageable) {
        return auditLedgerService.listEvents(topic, eventType, incidentId, pageable);
    }

    @GetMapping("/incidents/{incidentId}/timeline")
    @PreAuthorize("hasAnyRole('ADMIN', 'OPERATOR', 'VIEWER')")
    public List<AuditEventResponse> getIncidentTimeline(@PathVariable UUID incidentId) {
        return auditLedgerService.getIncidentTimeline(incidentId);
    }
}
