package io.pulseops.escalation.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "oncall_users")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class OncallUserEntity {

    @Id
    private UUID id;

    @Column(name = "username", nullable = false, unique = true, length = 128)
    private String username;

    @Column(name = "email", nullable = false, length = 255)
    private String email;

    @Column(name = "display_name", nullable = false, length = 150)
    private String displayName;

    @Column(name = "slack_webhook_url", length = 512)
    private String slackWebhookUrl;

    @Column(name = "active", nullable = false)
    private boolean active;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    public static OncallUserEntity create(
            String username,
            String email,
            String displayName,
            String slackWebhookUrl,
            Instant now) {
        OncallUserEntity user = new OncallUserEntity();
        user.id = UUID.randomUUID();
        user.username = username;
        user.email = email;
        user.displayName = displayName;
        user.slackWebhookUrl = slackWebhookUrl;
        user.active = true;
        user.createdAt = now;
        user.updatedAt = now;
        return user;
    }

    public void update(String email, String displayName, String slackWebhookUrl, boolean active, Instant now) {
        this.email = email;
        this.displayName = displayName;
        this.slackWebhookUrl = slackWebhookUrl;
        this.active = active;
        this.updatedAt = now;
    }
}
