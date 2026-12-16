package com.paylink.paylink_backend.notification.service;

import com.paylink.paylink_backend.common.entity.Notification;
import com.paylink.paylink_backend.common.entity.NotificationAttempt;
import com.paylink.paylink_backend.common.entity.NotificationChannel;
import com.paylink.paylink_backend.common.entity.NotificationStatus;
import com.paylink.paylink_backend.common.entity.Payment;
import com.paylink.paylink_backend.common.entity.User;
import com.paylink.paylink_backend.common.event.PaymentCompletedEvent;
import com.paylink.paylink_backend.common.event.PaymentFailedEvent;
import com.paylink.paylink_backend.common.repository.UserRepository;
import com.paylink.paylink_backend.notification.provider.NotificationMessage;
import com.paylink.paylink_backend.notification.provider.NotificationSender;
import com.paylink.paylink_backend.notification.repository.NotificationAttemptRepository;
import com.paylink.paylink_backend.notification.repository.NotificationRepository;
import com.paylink.paylink_backend.payment.repository.PaymentRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

@Service
public class NotificationService {

    private static final Logger log = LoggerFactory.getLogger(NotificationService.class);
    private static final String EVENT_PAYMENT_COMPLETED = "PAYMENT_COMPLETED";
    private static final String EVENT_PAYMENT_FAILED = "PAYMENT_FAILED";
    private static final String OUTCOME_SUCCESS = "SUCCESS";
    private static final String OUTCOME_FAILED = "FAILED";
    private static final int MAX_ERROR_DETAIL_LENGTH = 500;

    private final NotificationRepository notificationRepository;
    private final NotificationAttemptRepository notificationAttemptRepository;
    private final UserRepository userRepository;
    private final PaymentRepository paymentRepository;
    private final List<NotificationSender> senders;
    private final int maxAttempts;

    public NotificationService(
            NotificationRepository notificationRepository,
            NotificationAttemptRepository notificationAttemptRepository,
            UserRepository userRepository,
            PaymentRepository paymentRepository,
            List<NotificationSender> senders,
            @Value("${notification.retry.max-attempts:3}") int maxAttempts) {
        this.notificationRepository = notificationRepository;
        this.notificationAttemptRepository = notificationAttemptRepository;
        this.userRepository = userRepository;
        this.paymentRepository = paymentRepository;
        this.senders = senders;
        this.maxAttempts = Math.max(1, maxAttempts);
    }

    public void handlePaymentCompleted(PaymentCompletedEvent event) {
        if (event == null || event.paymentId() == null || event.userId() == null) {
            log.warn("Ignoring invalid PaymentCompletedEvent: {}", event);
            return;
        }

        Optional<User> userOpt = userRepository.findById(Math.toIntExact(event.userId()));
        Optional<Payment> paymentOpt = paymentRepository.findById(event.paymentId());
        if (userOpt.isEmpty() || paymentOpt.isEmpty()) {
            log.warn("Skipping completion notification; missing user={} or payment={}",
                    event.userId(), event.paymentId());
            return;
        }

        User user = userOpt.get();
        Payment payment = paymentOpt.get();
        String subject = "PayLink Payment Completed";
        String body = String.format(
                "Your payment %s of %s EGP to %s succeeded (fee: %s EGP, ref: %s).",
                payment.getPaymentReference(),
                event.amount(),
                event.billerCode(),
                event.fee(),
                event.billerReference()
        );

        dispatchAllChannels(user, payment, EVENT_PAYMENT_COMPLETED, subject, body);
    }

    public void handlePaymentFailed(PaymentFailedEvent event) {
        if (event == null || event.paymentId() == null || event.userId() == null) {
            log.warn("Ignoring invalid PaymentFailedEvent: {}", event);
            return;
        }

        Optional<User> userOpt = userRepository.findById(Math.toIntExact(event.userId()));
        Optional<Payment> paymentOpt = paymentRepository.findById(event.paymentId());
        if (userOpt.isEmpty() || paymentOpt.isEmpty()) {
            log.warn("Skipping failure notification; missing user={} or payment={}",
                    event.userId(), event.paymentId());
            return;
        }

        User user = userOpt.get();
        Payment payment = paymentOpt.get();
        String subject = "PayLink Payment Failed";
        String body = String.format(
                "Your payment %s of %s EGP to %s failed. Reason: %s.",
                payment.getPaymentReference(),
                event.amount(),
                event.billerCode(),
                event.reason()
        );

        dispatchAllChannels(user, payment, EVENT_PAYMENT_FAILED, subject, body);
    }

    private void dispatchAllChannels(
            User user,
            Payment payment,
            String eventType,
            String subject,
            String body) {
        NotificationMessage message = new NotificationMessage(
                user.getUserId(),
                user.getPhone(),
                user.getEmail(),
                eventType,
                subject,
                body
        );

        for (NotificationSender sender : senders) {
            try {
                sendWithRetries(user, payment, eventType, sender, message);
            } catch (Exception ex) {
                log.error("Unexpected error while processing {} notification for payment {}",
                        sender.channel(), payment.getId(), ex);
            }
        }
    }

    private void sendWithRetries(
            User user,
            Payment payment,
            String eventType,
            NotificationSender sender,
            NotificationMessage message) {
        NotificationChannel channel = sender.channel();

        Optional<Notification> existingOpt = notificationRepository
                .findByPaymentIdAndUserUserIdAndEventTypeAndChannel(
                        payment.getId(),
                        user.getUserId(),
                        eventType,
                        channel
                );

        Notification notification;
        if (existingOpt.isPresent()) {
            notification = existingOpt.get();
            if (notification.getStatus() == NotificationStatus.SENT
                    || notification.getStatus() == NotificationStatus.UNDELIVERED) {
                log.debug("Notification already finalized ({}) for payment={} channel={}",
                        notification.getStatus(), payment.getId(), channel);
                return;
            }
        } else {
            notification = new Notification();
            notification.setUser(user);
            notification.setPayment(payment);
            notification.setChannel(channel);
            notification.setEventType(eventType);
            notification.setStatus(NotificationStatus.PENDING);
            notification.setCreatedAt(Instant.now());
            notification = notificationRepository.save(notification);
        }

        boolean delivered = false;
        for (int attemptNum = 1; attemptNum <= maxAttempts; attemptNum++) {
            NotificationAttempt attempt = new NotificationAttempt();
            attempt.setNotification(notification);
            attempt.setAttemptNumber(attemptNum);
            attempt.setAttemptedAt(Instant.now());

            try {
                sender.send(message);
                attempt.setOutcome(OUTCOME_SUCCESS);
                notificationAttemptRepository.save(attempt);
                delivered = true;
                break;
            } catch (RuntimeException ex) {
                attempt.setOutcome(OUTCOME_FAILED);
                attempt.setErrorDetail(truncate(ex.getMessage()));
                notificationAttemptRepository.save(attempt);
                log.warn("Notification attempt {}/{} failed for payment={} channel={}: {}",
                        attemptNum, maxAttempts, payment.getId(), channel, ex.getMessage());
            }
        }

        notification.setStatus(delivered ? NotificationStatus.SENT : NotificationStatus.UNDELIVERED);
        notificationRepository.save(notification);
    }

    private String truncate(String value) {
        if (value == null) {
            return null;
        }
        if (value.length() <= MAX_ERROR_DETAIL_LENGTH) {
            return value;
        }
        return value.substring(0, MAX_ERROR_DETAIL_LENGTH);
    }
}