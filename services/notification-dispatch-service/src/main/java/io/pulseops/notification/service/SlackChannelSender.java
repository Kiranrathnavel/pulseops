package io.pulseops.notification.service;

import io.pulseops.notification.domain.NotificationChannel;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.net.URI;
import java.time.Duration;
import java.util.Map;
import java.util.Set;

@Component
public class SlackChannelSender implements NotificationChannelSender {

    private static final Set<String> BLOCKED_METADATA_HOSTS = Set.of(
            "169.254.169.254",
            "metadata.google.internal",
            "metadata.goog"
    );

    private final RestClient restClient;

    public SlackChannelSender(RestClient.Builder restClientBuilder) {
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(Duration.ofSeconds(3));
        requestFactory.setReadTimeout(Duration.ofSeconds(5));
        this.restClient = restClientBuilder.requestFactory(requestFactory).build();
    }

    @Override
    public NotificationChannel channel() {
        return NotificationChannel.SLACK;
    }

    @Override
    public void send(String recipientWebhookUrl, String subject, String body) {
        URI uri = validateWebhookUri(recipientWebhookUrl);
        String text = (subject == null || subject.isBlank()) ? body : "*" + subject + "*\n" + body;
        restClient.post()
                .uri(uri)
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("text", text))
                .retrieve()
                .toBodilessEntity();
    }

    private URI validateWebhookUri(String rawUrl) {
        if (rawUrl == null || rawUrl.isBlank()) {
            throw new IllegalArgumentException("Slack webhook URL must not be blank");
        }
        URI uri = URI.create(rawUrl.trim());
        String scheme = uri.getScheme();
        if (scheme == null || (!"https".equalsIgnoreCase(scheme) && !"http".equalsIgnoreCase(scheme))) {
            throw new IllegalArgumentException("Unsupported webhook scheme: " + scheme);
        }
        String host = uri.getHost();
        if (host == null || BLOCKED_METADATA_HOSTS.contains(host.toLowerCase())) {
            throw new IllegalArgumentException("Blocked or invalid webhook host: " + host);
        }
        return uri;
    }
}
