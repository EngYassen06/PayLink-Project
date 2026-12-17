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
import com.paylink.paylink_backend.notification.service.NotificationTemplateService.RenderedTemplate;
import com.paylink.paylink_backend.payment.repository.PaymentRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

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
    private final NotificationTemplateService templateService;
    private final List<NotificationSender> senders;
    private final int maxAttempts;
    private NotificationService self;

    @Autowired
    public NotificationService(
            NotificationRepository notificationRepository,
            NotificationAttemptRepository notificationAttemptRepository,
            UserRepository userRepository,
            PaymentRepository paymentRepository,
            NotificationTemplateService templateService,
            List<NotificationSender> senders,
            @Value("${notification.retry.max-attempts:3}") int maxAttempts) {
        this.notificationRepository = notificationRepository;
        this.notificationAttemptRepository = notificationAttemptRepository;
        this.userRepository = userRepository;
        this.paymentRepository = paymentRepository;
        this.templateService = templateService;
        this.senders = senders;
        this.maxAttempts = Math.max(1, maxAttempts);
        this.self = this;
    }

    @Autowired
    public void setSelf(@Lazy NotificationService self) {
        if (self != null) {
            this.self = self;
        }
    }

    public void handlePaymentCompleted(PaymentCompletedEvent event) {
        if (event == null || event.paymentId() == null || event.userId() == null) {
            log.warn("Ignoring invalid PaymentCompletedEvent: {}", event);
            return;
        }

        Optional<NotificationContext> contextOpt =
                resolveContext(event.userId(), event.paymentId(), EVENT_PAYMENT_COMPLETED);
        if (contextOpt.isEmpty()) {
            return;
        }

        NotificationContext context = contextOpt.get();
        RenderedTemplate template = templateService.renderPaymentCompleted(
                context.user(), context.payment(), event);
        dispatchAllChannels(
                context.user(), context.payment(), EVENT_PAYMENT_COMPLETED, template);
    }

    public void handlePaymentFailed(PaymentFailedEvent event) {
        if (event == null || event.paymentId() == null || event.userId() == null) {
            log.warn("Ignoring invalid PaymentFailedEvent: {}", event);
            return;
        }

        Optional<NotificationContext> contextOpt =
                resolveContext(event.userId(), event.paymentId(), EVENT_PAYMENT_FAILED);
        if (contextOpt.isEmpty()) {
            return;
        }

        NotificationContext context = contextOpt.get();
        RenderedTemplate template = templateService.renderPaymentFailed(
                context.user(), context.payment(), event);
        dispatchAllChannels(
                context.user(), context.payment(), EVENT_PAYMENT_FAILED, template);
    }

    private Optional<NotificationContext> resolveContext(
            Long userId,
            Long paymentId,
            String eventType) {
        Optional<User> userOpt = userRepository.findById(Math.toIntExact(userId));
        Optional<Payment> paymentOpt = paymentRepository.findById(paymentId);
        if (userOpt.isEmpty() || paymentOpt.isEmpty()) {
            log.warn("Skipping {} notification; missing user={} or payment={}",
                    eventType, userId, paymentId);
            return Optional.empty();
        }
        return Optional.of(new NotificationContext(userOpt.get(), paymentOpt.get()));
    }

    private void dispatchAllChannels(
            User user,
            Payment payment,
            String eventType,
            RenderedTemplate template) {
        NotificationMessage message = new NotificationMessage(
                user.getUserId(),
                user.getPhone(),
                user.getEmail(),
                eventType,
                template.subject(),
                template.body()
        );

        for (NotificationSender sender : senders) {
            try {
                self.processChannel(user, payment, eventType, sender, message);
            } catch (Exception ex) {
                log.error("Unexpected error while processing {} notification for payment {}",
                        sender.channel(), payment.getId(), ex);
            }
        }
    }

    @Transactional
    public void processChannel(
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
        int startAttempt = 1;
        if (existingOpt.isPresent()) {
            notification = existingOpt.get();
            if (notification.getStatus() == NotificationStatus.SENT
                    || notification.getStatus() == NotificationStatus.UNDELIVERED) {
                log.debug("Notification already finalized ({}) for payment={} channel={}",
                        notification.getStatus(), payment.getId(), channel);
                return;
            }
            if (notification.getId() != null) {
                int existingCount = notificationAttemptRepository
                        .findByNotificationIdOrderByAttemptNumberAsc(notification.getId())
                        .size();
                startAttempt = existingCount + 1;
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

        String missingRecipientError = validateRecipient(channel, user);
        if (missingRecipientError != null) {
            if (startAttempt <= maxAttempts) {
                recordFailedAttempt(notification, startAttempt, missingRecipientError);
            }
            notification.setStatus(NotificationStatus.UNDELIVERED);
            notificationRepository.save(notification);
            log.warn("Marking {} notification UNDELIVERED for payment={}: {}",
                    channel, payment.getId(), missingRecipientError);
            return;
        }

        boolean delivered = false;
        for (int attemptNum = startAttempt; attemptNum <= maxAttempts; attemptNum++) {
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

    private String validateRecipient(NotificationChannel channel, User user) {
        if (channel == NotificationChannel.SMS
                && (user.getPhone() == null || user.getPhone().isBlank())) {
            return "Missing recipient phone number for SMS notification";
        }
        if (channel == NotificationChannel.EMAIL
                && (user.getEmail() == null || user.getEmail().isBlank())) {
            return "Missing recipient email address for EMAIL notification";
        }
        return null;
    }

    private void recordFailedAttempt(
            Notification notification,
            int attemptNumber,
            String errorDetail) {
        NotificationAttempt attempt = new NotificationAttempt();
        attempt.setNotification(notification);
        attempt.setAttemptNumber(attemptNumber);
        attempt.setAttemptedAt(Instant.now());
        attempt.setOutcome(OUTCOME_FAILED);
        attempt.setErrorDetail(truncate(errorDetail));
        notificationAttemptRepository.save(attempt);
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

    private record NotificationContext(User user, Payment payment) {
    }
}