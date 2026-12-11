package io.pulseops.audit.api;

import io.pulseops.audit.api.dto.ReplayRequest;
import io.pulseops.audit.api.dto.ReplayResponse;
import io.pulseops.audit.service.ReplayService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/replay")
@RequiredArgsConstructor
public class ReplayController {

    private final ReplayService replayService;

    @PostMapping
    @PreAuthorize("hasRole('ADMIN')")
    public ReplayResponse replay(
            @Valid @RequestBody ReplayRequest request,
            Authentication authentication) {
        String actor = authentication == null ? "unknown" : authentication.getName();
        return replayService.replayEvents(request, actor);
    }
}
