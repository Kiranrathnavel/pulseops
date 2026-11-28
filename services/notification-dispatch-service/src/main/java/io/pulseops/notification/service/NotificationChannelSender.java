package io.pulseops.notification.service;

import io.pulseops.notification.domain.NotificationChannel;

public interface NotificationChannelSender {

    NotificationChannel channel();

    void send(String recipient, String subject, String body);
}
