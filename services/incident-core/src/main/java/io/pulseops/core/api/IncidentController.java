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
    public Page<IncidentSummaryResponse> listIncidents(
            @RequestParam(required = false) IncidentStatus status,
            @RequestParam(required = false) IncidentPriority priority,
            @PageableDefault(size = 20, sort = "createdAt", direction = Sort.Direction.DESC) Pageable pageable) {
        return incidentService.listIncidents(status, priority, pageable);
    }

    @GetMapping("/{id}")
    public IncidentResponse getIncident(@PathVariable UUID id) {
        return incidentService.getIncident(id);
    }

    @PatchMapping("/{id}")
    public IncidentResponse updateIncident(
            @PathVariable UUID id,
            @Valid @RequestBody UpdateIncidentRequest request) {
        return incidentService.updateIncident(id, request);
    }

    @PostMapping("/{id}/annotations")
    public ResponseEntity<AnnotationResponse> addAnnotation(
            @PathVariable UUID id,
            @Valid @RequestBody AddAnnotationRequest request) {
        AnnotationResponse created = incidentService.addAnnotation(id, request);
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }
}
