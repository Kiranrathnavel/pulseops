package io.pulseops.notification.repository;

import io.pulseops.notification.domain.NotificationChannel;
import io.pulseops.notification.domain.NotificationEntity;
import io.pulseops.notification.domain.NotificationStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface NotificationRepository extends JpaRepository<NotificationEntity, UUID> {

    boolean existsBySourceEventIdAndRecipientAndChannel(
            String sourceEventId,
            String recipient,
            NotificationChannel channel
    );

    Page<NotificationEntity> findByIncidentId(UUID incidentId, Pageable pageable);

    Page<NotificationEntity> findByStatus(NotificationStatus status, Pageable pageable);

    Page<NotificationEntity> findByIncidentIdAndStatus(UUID incidentId, NotificationStatus status, Pageable pageable);
}
