package com.paylink.paylink_backend.notification.repository;

import com.paylink.paylink_backend.common.entity.Notification;
import com.paylink.paylink_backend.common.entity.NotificationChannel;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface NotificationRepository extends JpaRepository<Notification, Long> {

    Optional<Notification> findByPaymentIdAndUserUserIdAndEventTypeAndChannel(
            Long paymentId,
            Integer userId,
            String eventType,
            NotificationChannel channel
    );

    List<Notification> findByPaymentId(Long paymentId);

    List<Notification> findByUserUserIdOrderByCreatedAtDesc(Integer userId);
}