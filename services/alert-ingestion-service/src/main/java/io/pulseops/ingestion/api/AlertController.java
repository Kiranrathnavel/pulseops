package io.pulseops.ingestion.api;

import io.pulseops.ingestion.api.dto.AlertDetailResponse;
import io.pulseops.ingestion.api.dto.AlertIngestRequest;
import io.pulseops.ingestion.api.dto.AlertIngestResponse;
import io.pulseops.ingestion.service.AlertIngestionService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/alerts")
@RequiredArgsConstructor
public class AlertController {

    private final AlertIngestionService alertIngestionService;

    @PostMapping
    @PreAuthorize("hasAnyRole('ADMIN', 'SERVICE_ACCOUNT')")
    public ResponseEntity<AlertIngestResponse> ingestAlert(@Valid @RequestBody AlertIngestRequest request) {
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(alertIngestionService.ingest(request));
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAnyRole('ADMIN', 'OPERATOR', 'VIEWER')")
    public AlertDetailResponse getAlert(@PathVariable UUID id) {
        return alertIngestionService.getAlert(id);
    }
}
