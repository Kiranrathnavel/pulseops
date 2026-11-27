package io.pulseops.incident.api;

import io.pulseops.incident.api.dto.CreateIncidentFromAlertRequest;
import io.pulseops.incident.api.dto.CreateIncidentFromAlertResponse;
import io.pulseops.incident.service.IncidentService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/internal/v1/incidents")
@RequiredArgsConstructor
public class InternalIncidentController {

    private final IncidentService incidentService;

    @PostMapping
    public ResponseEntity<CreateIncidentFromAlertResponse> createIncidentFromAlert(
            @Valid @RequestBody CreateIncidentFromAlertRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(incidentService.createFromAlert(request));
    }
}
