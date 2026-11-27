package io.pulseops.core.api;

import io.pulseops.core.api.dto.AlertDetailResponse;
import io.pulseops.core.api.dto.AlertIngestRequest;
import io.pulseops.core.api.dto.AlertIngestResponse;
import io.pulseops.core.service.AlertIngestionService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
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
    public ResponseEntity<AlertIngestResponse> ingestAlert(@Valid @RequestBody AlertIngestRequest request) {
        AlertIngestResponse response = alertIngestionService.ingest(request);
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    @GetMapping("/{id}")
    public AlertDetailResponse getAlert(@PathVariable UUID id) {
        return alertIngestionService.getAlert(id);
    }
}
