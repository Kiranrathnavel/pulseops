package io.pulseops.notification.repository;

import io.pulseops.notification.domain.NotificationAttemptEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface NotificationAttemptRepository extends JpaRepository<NotificationAttemptEntity, UUID> {

    List<NotificationAttemptEntity> findByNotificationIdOrderByAttemptNumberAsc(UUID notificationId);

    List<NotificationAttemptEntity> findByNotificationIdInOrderByNotificationIdAscAttemptNumberAsc(Collection<UUID> notificationIds);
}
