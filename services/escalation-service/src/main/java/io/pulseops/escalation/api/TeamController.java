package io.pulseops.escalation.api;

import io.pulseops.escalation.api.dto.DirectoryDtos.AddTeamMemberRequest;
import io.pulseops.escalation.api.dto.DirectoryDtos.CreateTeamRequest;
import io.pulseops.escalation.api.dto.DirectoryDtos.TeamResponse;
import io.pulseops.escalation.service.DirectoryService;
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

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/teams")
@RequiredArgsConstructor
public class TeamController {

    private final DirectoryService directoryService;

    @GetMapping
    @PreAuthorize("hasAnyRole('ADMIN', 'OPERATOR', 'VIEWER')")
    public List<TeamResponse> listTeams() {
        return directoryService.listTeams();
    }

    @PostMapping
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<TeamResponse> createTeam(@Valid @RequestBody CreateTeamRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(directoryService.createTeam(request));
    }

    @PostMapping("/{teamId}/members")
    @PreAuthorize("hasRole('ADMIN')")
    public TeamResponse addMember(
            @PathVariable UUID teamId,
            @Valid @RequestBody AddTeamMemberRequest request) {
        return directoryService.addTeamMember(teamId, request);
    }
}
