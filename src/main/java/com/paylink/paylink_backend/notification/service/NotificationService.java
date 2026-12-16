package com.paylink.paylink_backend.notification.service;

import com.paylink.paylink_backend.common.event.PaymentCompletedEvent;
import com.paylink.paylink_backend.common.event.PaymentFailedEvent;
import com.paylink.paylink_backend.common.repository.UserRepository;
import com.paylink.paylink_backend.notification.provider.NotificationSender;
import com.paylink.paylink_backend.notification.repository.NotificationAttemptRepository;
import com.paylink.paylink_backend.notification.repository.NotificationRepository;
import com.paylink.paylink_backend.payment.repository.PaymentRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
public class NotificationService {

    public NotificationService(
            NotificationRepository notificationRepository,
            NotificationAttemptRepository notificationAttemptRepository,
            UserRepository userRepository,
            PaymentRepository paymentRepository,
            List<NotificationSender> senders,
            @Value("${notification.retry.max-attempts:3}") int maxAttempts) {
    }

    public void handlePaymentCompleted(PaymentCompletedEvent event) {
        throw new UnsupportedOperationException("Not implemented yet");
    }

    public void handlePaymentFailed(PaymentFailedEvent event) {
        throw new UnsupportedOperationException("Not implemented yet");
    }
}