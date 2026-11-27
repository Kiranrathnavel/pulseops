package io.pulseops.core.api;

import io.pulseops.core.api.dto.AddAnnotationRequest;
import io.pulseops.core.api.dto.AnnotationResponse;
import io.pulseops.core.api.dto.IncidentResponse;
import io.pulseops.core.api.dto.IncidentSummaryResponse;
import io.pulseops.core.api.dto.UpdateIncidentRequest;
import io.pulseops.core.domain.IncidentPriority;
import io.pulseops.core.domain.IncidentStatus;
import io.pulseops.core.service.IncidentService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/incidents")
@RequiredArgsConstructor
public class IncidentController {

    private final IncidentService incidentService;

    @GetMapping
    @PreAuthorize("hasAnyRole('ADMIN', 'OPERATOR', 'VIEWER')")
    public Page<IncidentSummaryResponse> listIncidents(
            @RequestParam(required = false) IncidentStatus status,
            @RequestParam(required = false) IncidentPriority priority,
            @PageableDefault(size = 20, sort = "createdAt", direction = Sort.Direction.DESC) Pageable pageable) {
        return incidentService.listIncidents(status, priority, pageable);
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAnyRole('ADMIN', 'OPERATOR', 'VIEWER')")
    public IncidentResponse getIncident(@PathVariable UUID id) {
        return incidentService.getIncident(id);
    }

    @PatchMapping("/{id}")
    @PreAuthorize("hasAnyRole('ADMIN', 'OPERATOR')")
    public IncidentResponse updateIncident(
            @PathVariable UUID id,
            @Valid @RequestBody UpdateIncidentRequest request,
            Authentication authentication) {
        String effectiveActor = (request.actor() == null || request.actor().isBlank())
                ? authentication.getName()
                : request.actor();
        UpdateIncidentRequest normalized = new UpdateIncidentRequest(
                request.status(),
                request.note(),
                effectiveActor
        );
        return incidentService.updateIncident(id, normalized);
    }

    @PostMapping("/{id}/annotations")
    @PreAuthorize("hasAnyRole('ADMIN', 'OPERATOR')")
    public ResponseEntity<AnnotationResponse> addAnnotation(
            @PathVariable UUID id,
            @Valid @RequestBody AddAnnotationRequest request,
            Authentication authentication) {
        String effectiveActor = (request.actor() == null || request.actor().isBlank())
                ? authentication.getName()
                : request.actor();
        AddAnnotationRequest normalized = new AddAnnotationRequest(request.note(), effectiveActor);
        AnnotationResponse created = incidentService.addAnnotation(id, normalized);
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }
}
