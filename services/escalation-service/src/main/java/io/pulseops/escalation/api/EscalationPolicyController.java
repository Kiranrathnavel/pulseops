package io.pulseops.escalation.api;

import io.pulseops.escalation.api.dto.PolicyDtos.EscalationJobResponse;
import io.pulseops.escalation.api.dto.PolicyDtos.PolicyResponse;
import io.pulseops.escalation.api.dto.PolicyDtos.PolicyUpsertRequest;
import io.pulseops.escalation.service.DirectoryService;
import io.pulseops.escalation.service.EscalationJobService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/escalation-policies")
@RequiredArgsConstructor
public class EscalationPolicyController {

    private final DirectoryService directoryService;
    private final EscalationJobService jobService;

    @GetMapping
    @PreAuthorize("hasAnyRole('ADMIN', 'OPERATOR', 'VIEWER')")
    public List<PolicyResponse> listPolicies() {
        return directoryService.listPolicies();
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAnyRole('ADMIN', 'OPERATOR', 'VIEWER')")
    public PolicyResponse getPolicy(@PathVariable UUID id) {
        return directoryService.getPolicy(id);
    }

    @PostMapping
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<PolicyResponse> createPolicy(@Valid @RequestBody PolicyUpsertRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(directoryService.createPolicy(request));
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    public PolicyResponse updatePolicy(@PathVariable UUID id, @Valid @RequestBody PolicyUpsertRequest request) {
        return directoryService.updatePolicy(id, request);
    }

    @DeleteMapping("/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<Void> deletePolicy(@PathVariable UUID id) {
        directoryService.deletePolicy(id);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/jobs")
    @PreAuthorize("hasAnyRole('ADMIN', 'OPERATOR', 'VIEWER')")
    public List<EscalationJobResponse> listJobs(@RequestParam(name = "incident_id", required = false) UUID incidentId) {
        return jobService.listJobs(incidentId);
    }
}
