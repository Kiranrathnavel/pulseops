package io.pulseops.escalation.api.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class DirectoryDtos {

    private DirectoryDtos() {
    }

    public record CreateUserRequest(
            @NotBlank @Size(max = 128) String username,
            @NotBlank @Email @Size(max = 255) String email,
            @NotBlank @Size(max = 150) String displayName,
            @Size(max = 512) String slackWebhookUrl
    ) {
    }

    public record UserResponse(
            UUID id,
            String username,
            String email,
            String displayName,
            String slackWebhookUrl,
            boolean active,
            Instant createdAt
    ) {
    }

    public record CreateTeamRequest(
            @NotBlank @Size(max = 128) String name,
            @Size(max = 500) String description
    ) {
    }

    public record AddTeamMemberRequest(
            UUID userId,
            int tierOrder
    ) {
    }

    public record TeamResponse(
            UUID id,
            String name,
            String description,
            List<TeamMemberResponse> members,
            Instant createdAt
    ) {
    }

    public record TeamMemberResponse(
            UUID userId,
            String username,
            String email,
            int tierOrder
    ) {
    }
}
