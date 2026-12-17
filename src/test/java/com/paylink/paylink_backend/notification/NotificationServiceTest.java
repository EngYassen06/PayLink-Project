package com.paylink.paylink_backend.notification;

import com.paylink.paylink_backend.common.entity.Notification;
import com.paylink.paylink_backend.common.entity.NotificationAttempt;
import com.paylink.paylink_backend.common.entity.NotificationChannel;
import com.paylink.paylink_backend.common.entity.NotificationStatus;
import com.paylink.paylink_backend.common.entity.Payment;
import com.paylink.paylink_backend.common.entity.User;
import com.paylink.paylink_backend.common.event.PaymentCompletedEvent;
import com.paylink.paylink_backend.common.event.PaymentFailedEvent;
import com.paylink.paylink_backend.common.repository.UserRepository;
import com.paylink.paylink_backend.notification.provider.NotificationDeliveryException;
import com.paylink.paylink_backend.notification.provider.NotificationMessage;
import com.paylink.paylink_backend.notification.provider.NotificationSender;
import com.paylink.paylink_backend.notification.repository.NotificationAttemptRepository;
import com.paylink.paylink_backend.notification.repository.NotificationRepository;
import com.paylink.paylink_backend.notification.service.NotificationService;
import com.paylink.paylink_backend.notification.service.NotificationTemplateService;
import com.paylink.paylink_backend.payment.repository.PaymentRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import static org.mockito.Mockito.lenient;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class NotificationServiceTest {

    @Mock
    private NotificationRepository notificationRepository;

    @Mock
    private NotificationAttemptRepository attemptRepository;

    @Mock
    private UserRepository userRepository;

    @Mock
    private PaymentRepository paymentRepository;

    @Mock
    private NotificationSender smsSender;

    @Mock
    private NotificationSender pushSender;

    @Mock
    private NotificationSender emailSender;

    private NotificationService notificationService;
    private User customer;
    private Payment completedPayment;

    @BeforeEach
    void setUp() {
        lenient().when(smsSender.channel()).thenReturn(NotificationChannel.SMS);
        lenient().when(pushSender.channel()).thenReturn(NotificationChannel.PUSH);
        lenient().when(emailSender.channel()).thenReturn(NotificationChannel.EMAIL);

        notificationService = new NotificationService(
                notificationRepository,
                attemptRepository,
                userRepository,
                paymentRepository,
                new NotificationTemplateService(),
                List.of(smsSender, pushSender, emailSender),
                3
        );

        customer = new User();
        customer.setUserId(1);
        customer.setFullName("Sara Ahmed");
        customer.setPhone("+201001234567");
        customer.setEmail("sara@paylink.eg");

        completedPayment = new Payment();
        completedPayment.setId(100L);
        completedPayment.setPaymentReference("PAY-100");
        completedPayment.setStatus("COMPLETED");
    }

    @Test
    void paymentCompleted_sendsAllChannelsAndMarksNotificationsSent() {
        PaymentCompletedEvent event = new PaymentCompletedEvent(
                100L, 1L, "ELECTRO", new BigDecimal("350.00"),
                new BigDecimal("2.50"), "BILLER-REF-1", Instant.now(), null, null
        );

        when(userRepository.findById(1)).thenReturn(Optional.of(customer));
        when(paymentRepository.findById(100L)).thenReturn(Optional.of(completedPayment));
        when(notificationRepository.findByPaymentIdAndUserUserIdAndEventTypeAndChannel(
                any(), any(), any(), any())).thenReturn(Optional.empty());
        when(notificationRepository.save(any(Notification.class)))
                .thenAnswer(inv -> inv.getArgument(0));
        when(attemptRepository.save(any(NotificationAttempt.class)))
                .thenAnswer(inv -> inv.getArgument(0));

        notificationService.handlePaymentCompleted(event);

        verify(smsSender, times(1)).send(any(NotificationMessage.class));
        verify(pushSender, times(1)).send(any(NotificationMessage.class));
        verify(emailSender, times(1)).send(any(NotificationMessage.class));

        ArgumentCaptor<Notification> notifCaptor = ArgumentCaptor.forClass(Notification.class);
        verify(notificationRepository, times(6)).save(notifCaptor.capture());

        Map<NotificationChannel, NotificationStatus> finalStatuses = notifCaptor.getAllValues()
                .stream()
                .collect(Collectors.toMap(
                        Notification::getChannel,
                        Notification::getStatus,
                        (first, second) -> second
                ));
        assertEquals(NotificationStatus.SENT, finalStatuses.get(NotificationChannel.SMS));
        assertEquals(NotificationStatus.SENT, finalStatuses.get(NotificationChannel.PUSH));
        assertEquals(NotificationStatus.SENT, finalStatuses.get(NotificationChannel.EMAIL));

        ArgumentCaptor<NotificationAttempt> attemptCaptor =
                ArgumentCaptor.forClass(NotificationAttempt.class);
        verify(attemptRepository, times(3)).save(attemptCaptor.capture());
        assertTrue(attemptCaptor.getAllValues().stream()
                .allMatch(a -> "SUCCESS".equals(a.getOutcome()) && a.getAttemptNumber() == 1));
    }

    @Test
    void paymentFailed_sendsAllChannelsWithFailureReason() {
        Payment failedPayment = new Payment();
        failedPayment.setId(101L);
        failedPayment.setPaymentReference("PAY-101");
        failedPayment.setStatus("FAILED");

        PaymentFailedEvent event = new PaymentFailedEvent(
                101L, 1L, "AQUA", new BigDecimal("200.00"),
                "Amount exceeds bill due", Instant.now()
        );

        when(userRepository.findById(1)).thenReturn(Optional.of(customer));
        when(paymentRepository.findById(101L)).thenReturn(Optional.of(failedPayment));
        when(notificationRepository.findByPaymentIdAndUserUserIdAndEventTypeAndChannel(
                any(), any(), any(), any())).thenReturn(Optional.empty());
        when(notificationRepository.save(any(Notification.class)))
                .thenAnswer(inv -> inv.getArgument(0));
        when(attemptRepository.save(any(NotificationAttempt.class)))
                .thenAnswer(inv -> inv.getArgument(0));

        notificationService.handlePaymentFailed(event);

        ArgumentCaptor<NotificationMessage> smsMsgCaptor =
                ArgumentCaptor.forClass(NotificationMessage.class);
        verify(smsSender).send(smsMsgCaptor.capture());
        assertTrue(smsMsgCaptor.getValue().body().contains("Amount exceeds bill due"));
        assertEquals("PAYMENT_FAILED", smsMsgCaptor.getValue().eventType());
        verify(pushSender, times(1)).send(any(NotificationMessage.class));
        verify(emailSender, times(1)).send(any(NotificationMessage.class));
    }

    @Test
    void transientFailure_retriesAndMarksSentWhenSecondAttemptSucceeds() {
        PaymentCompletedEvent event = new PaymentCompletedEvent(
                100L, 1L, "ELECTRO", new BigDecimal("350.00"),
                new BigDecimal("2.50"), "BILLER-REF-2", Instant.now(), null, null
        );

        when(userRepository.findById(1)).thenReturn(Optional.of(customer));
        when(paymentRepository.findById(100L)).thenReturn(Optional.of(completedPayment));
        when(notificationRepository.findByPaymentIdAndUserUserIdAndEventTypeAndChannel(
                any(), any(), any(), any())).thenReturn(Optional.empty());
        when(notificationRepository.save(any(Notification.class)))
                .thenAnswer(inv -> inv.getArgument(0));
        when(attemptRepository.save(any(NotificationAttempt.class)))
                .thenAnswer(inv -> inv.getArgument(0));

        doThrow(new NotificationDeliveryException("Temporary SMS gateway timeout"))
                .doNothing()
                .when(smsSender).send(any(NotificationMessage.class));

        notificationService.handlePaymentCompleted(event);

        verify(smsSender, times(2)).send(any(NotificationMessage.class));
        ArgumentCaptor<NotificationAttempt> attemptCaptor =
                ArgumentCaptor.forClass(NotificationAttempt.class);
        verify(attemptRepository, times(4)).save(attemptCaptor.capture());

        List<NotificationAttempt> smsAttempts = attemptCaptor.getAllValues().stream()
                .filter(a -> a.getNotification().getChannel() == NotificationChannel.SMS)
                .toList();
        assertEquals(2, smsAttempts.size());
        assertEquals("FAILED", smsAttempts.get(0).getOutcome());
        assertEquals(1, smsAttempts.get(0).getAttemptNumber());
        assertEquals("SUCCESS", smsAttempts.get(1).getOutcome());
        assertEquals(2, smsAttempts.get(1).getAttemptNumber());
        assertEquals(NotificationStatus.SENT, smsAttempts.get(1).getNotification().getStatus());
    }

    @Test
    void hardCase5_smsUnavailable_retriesThreeTimesMarksUndeliveredAndLeavesPaymentCompleted() {
        PaymentCompletedEvent event = new PaymentCompletedEvent(
                100L, 1L, "ELECTRO", new BigDecimal("350.00"),
                new BigDecimal("2.50"), "BILLER-REF-HC5", Instant.now(), null, null
        );

        when(userRepository.findById(1)).thenReturn(Optional.of(customer));
        when(paymentRepository.findById(100L)).thenReturn(Optional.of(completedPayment));
        when(notificationRepository.findByPaymentIdAndUserUserIdAndEventTypeAndChannel(
                any(), any(), any(), any())).thenReturn(Optional.empty());
        when(notificationRepository.save(any(Notification.class)))
                .thenAnswer(inv -> inv.getArgument(0));
        when(attemptRepository.save(any(NotificationAttempt.class)))
                .thenAnswer(inv -> inv.getArgument(0));

        doThrow(new NotificationDeliveryException("SMS service unavailable"))
                .when(smsSender).send(any(NotificationMessage.class));
        doNothing().when(pushSender).send(any(NotificationMessage.class));
        doNothing().when(emailSender).send(any(NotificationMessage.class));

        assertDoesNotThrow(() -> notificationService.handlePaymentCompleted(event));

        verify(smsSender, times(3)).send(any(NotificationMessage.class));
        verify(pushSender, times(1)).send(any(NotificationMessage.class));
        verify(emailSender, times(1)).send(any(NotificationMessage.class));

        ArgumentCaptor<NotificationAttempt> attemptCaptor =
                ArgumentCaptor.forClass(NotificationAttempt.class);
        verify(attemptRepository, times(5)).save(attemptCaptor.capture());

        List<NotificationAttempt> smsAttempts = attemptCaptor.getAllValues().stream()
                .filter(a -> a.getNotification().getChannel() == NotificationChannel.SMS)
                .toList();
        assertEquals(3, smsAttempts.size());
        assertEquals(List.of(1, 2, 3),
                smsAttempts.stream().map(NotificationAttempt::getAttemptNumber).toList());
        assertTrue(smsAttempts.stream().allMatch(a -> "FAILED".equals(a.getOutcome())));
        assertEquals(NotificationStatus.UNDELIVERED,
                smsAttempts.get(2).getNotification().getStatus());

        assertEquals("COMPLETED", completedPayment.getStatus());
        verify(paymentRepository, never()).save(any());
    }

    @Test
    void duplicateEvent_skipsAlreadySentNotificationIdempotently() {
        Notification existingSentSms = new Notification();
        existingSentSms.setId(50L);
        existingSentSms.setUser(customer);
        existingSentSms.setPayment(completedPayment);
        existingSentSms.setChannel(NotificationChannel.SMS);
        existingSentSms.setEventType("PAYMENT_COMPLETED");
        existingSentSms.setStatus(NotificationStatus.SENT);

        PaymentCompletedEvent event = new PaymentCompletedEvent(
                100L, 1L, "ELECTRO", new BigDecimal("350.00"),
                new BigDecimal("2.50"), "BILLER-REF-DUP", Instant.now(), null, null
        );

        when(userRepository.findById(1)).thenReturn(Optional.of(customer));
        when(paymentRepository.findById(100L)).thenReturn(Optional.of(completedPayment));
        when(notificationRepository.findByPaymentIdAndUserUserIdAndEventTypeAndChannel(
                100L, 1, "PAYMENT_COMPLETED", NotificationChannel.SMS))
                .thenReturn(Optional.of(existingSentSms));
        when(notificationRepository.findByPaymentIdAndUserUserIdAndEventTypeAndChannel(
                100L, 1, "PAYMENT_COMPLETED", NotificationChannel.PUSH))
                .thenReturn(Optional.empty());
        when(notificationRepository.findByPaymentIdAndUserUserIdAndEventTypeAndChannel(
                100L, 1, "PAYMENT_COMPLETED", NotificationChannel.EMAIL))
                .thenReturn(Optional.empty());
        when(notificationRepository.save(any(Notification.class)))
                .thenAnswer(inv -> inv.getArgument(0));
        when(attemptRepository.save(any(NotificationAttempt.class)))
                .thenAnswer(inv -> inv.getArgument(0));

        notificationService.handlePaymentCompleted(event);

        verify(smsSender, never()).send(any(NotificationMessage.class));
        verify(pushSender, times(1)).send(any(NotificationMessage.class));
        verify(emailSender, times(1)).send(any(NotificationMessage.class));
    }
    @Test
    void missingUserOrPayment_skipsDispatchWithoutThrowing() {
        PaymentCompletedEvent event = new PaymentCompletedEvent(
                999L, 99L, "ELECTRO", new BigDecimal("100.00"),
                new BigDecimal("2.50"), "REF-999", Instant.now(), null, null
        );

        when(userRepository.findById(99)).thenReturn(Optional.empty());
        when(paymentRepository.findById(999L)).thenReturn(Optional.empty());

        assertDoesNotThrow(() -> notificationService.handlePaymentCompleted(event));

        verify(smsSender, never()).send(any(NotificationMessage.class));
        verify(pushSender, never()).send(any(NotificationMessage.class));
        verify(emailSender, never()).send(any(NotificationMessage.class));
        verify(notificationRepository, never()).save(any());
    }

    @Test
    void longErrorMessage_isTruncatedToColumnLimit() {
        PaymentCompletedEvent event = new PaymentCompletedEvent(
                100L, 1L, "ELECTRO", new BigDecimal("350.00"),
                new BigDecimal("2.50"), "BILLER-REF-LONG", Instant.now(), null, null
        );
        String longError = "E".repeat(700);

        when(userRepository.findById(1)).thenReturn(Optional.of(customer));
        when(paymentRepository.findById(100L)).thenReturn(Optional.of(completedPayment));
        when(notificationRepository.findByPaymentIdAndUserUserIdAndEventTypeAndChannel(
                any(), any(), any(), any())).thenReturn(Optional.empty());
        when(notificationRepository.save(any(Notification.class)))
                .thenAnswer(inv -> inv.getArgument(0));
        when(attemptRepository.save(any(NotificationAttempt.class)))
                .thenAnswer(inv -> inv.getArgument(0));

        doThrow(new NotificationDeliveryException(longError))
                .when(smsSender).send(any(NotificationMessage.class));

        notificationService.handlePaymentCompleted(event);

        ArgumentCaptor<NotificationAttempt> attemptCaptor =
                ArgumentCaptor.forClass(NotificationAttempt.class);
        verify(attemptRepository, times(5)).save(attemptCaptor.capture());

        List<NotificationAttempt> smsAttempts = attemptCaptor.getAllValues().stream()
                .filter(a -> a.getNotification().getChannel() == NotificationChannel.SMS)
                .toList();
        assertEquals(3, smsAttempts.size());
        assertTrue(smsAttempts.stream().allMatch(a -> a.getErrorDetail().length() == 500));
    }
    @Test
    void blankPhoneOrEmail_marksChannelUndeliveredWithoutCallingSender() {
        customer.setPhone("  ");
        customer.setEmail("");

        PaymentCompletedEvent event = new PaymentCompletedEvent(
                100L, 1L, "ELECTRO", new BigDecimal("350.00"),
                new BigDecimal("2.50"), "BILLER-REF-NO-CONTACT", Instant.now(), null, null
        );

        when(userRepository.findById(1)).thenReturn(Optional.of(customer));
        when(paymentRepository.findById(100L)).thenReturn(Optional.of(completedPayment));
        when(notificationRepository.findByPaymentIdAndUserUserIdAndEventTypeAndChannel(
                any(), any(), any(), any())).thenReturn(Optional.empty());
        when(notificationRepository.save(any(Notification.class)))
                .thenAnswer(inv -> inv.getArgument(0));
        when(attemptRepository.save(any(NotificationAttempt.class)))
                .thenAnswer(inv -> inv.getArgument(0));

        notificationService.handlePaymentCompleted(event);

        verify(smsSender, never()).send(any(NotificationMessage.class));
        verify(emailSender, never()).send(any(NotificationMessage.class));
        verify(pushSender, times(1)).send(any(NotificationMessage.class));

        ArgumentCaptor<Notification> notifCaptor = ArgumentCaptor.forClass(Notification.class);
        verify(notificationRepository, times(6)).save(notifCaptor.capture());

        Map<NotificationChannel, NotificationStatus> finalStatuses = notifCaptor.getAllValues()
                .stream()
                .collect(Collectors.toMap(
                        Notification::getChannel,
                        Notification::getStatus,
                        (first, second) -> second
                ));
        assertEquals(NotificationStatus.UNDELIVERED, finalStatuses.get(NotificationChannel.SMS));
        assertEquals(NotificationStatus.UNDELIVERED, finalStatuses.get(NotificationChannel.EMAIL));
        assertEquals(NotificationStatus.SENT, finalStatuses.get(NotificationChannel.PUSH));
    }

    @Test
    void pendingNotificationRedelivery_continuesAttemptNumberFromExistingAttempts() {
        Notification pendingSms = new Notification();
        pendingSms.setId(77L);
        pendingSms.setUser(customer);
        pendingSms.setPayment(completedPayment);
        pendingSms.setChannel(NotificationChannel.SMS);
        pendingSms.setEventType("PAYMENT_COMPLETED");
        pendingSms.setStatus(NotificationStatus.PENDING);

        NotificationAttempt existingAttempt1 = new NotificationAttempt();
        existingAttempt1.setNotification(pendingSms);
        existingAttempt1.setAttemptNumber(1);
        existingAttempt1.setOutcome("FAILED");

        PaymentCompletedEvent event = new PaymentCompletedEvent(
                100L, 1L, "ELECTRO", new BigDecimal("350.00"),
                new BigDecimal("2.50"), "BILLER-REF-RESUME", Instant.now(), null, null
        );

        when(userRepository.findById(1)).thenReturn(Optional.of(customer));
        when(paymentRepository.findById(100L)).thenReturn(Optional.of(completedPayment));
        when(notificationRepository.findByPaymentIdAndUserUserIdAndEventTypeAndChannel(
                100L, 1, "PAYMENT_COMPLETED", NotificationChannel.SMS))
                .thenReturn(Optional.of(pendingSms));
        when(notificationRepository.findByPaymentIdAndUserUserIdAndEventTypeAndChannel(
                100L, 1, "PAYMENT_COMPLETED", NotificationChannel.PUSH))
                .thenReturn(Optional.empty());
        when(notificationRepository.findByPaymentIdAndUserUserIdAndEventTypeAndChannel(
                100L, 1, "PAYMENT_COMPLETED", NotificationChannel.EMAIL))
                .thenReturn(Optional.empty());
        when(attemptRepository.findByNotificationIdOrderByAttemptNumberAsc(77L))
                .thenReturn(List.of(existingAttempt1));
        when(notificationRepository.save(any(Notification.class)))
                .thenAnswer(inv -> inv.getArgument(0));
        when(attemptRepository.save(any(NotificationAttempt.class)))
                .thenAnswer(inv -> inv.getArgument(0));

        notificationService.handlePaymentCompleted(event);

        ArgumentCaptor<NotificationAttempt> attemptCaptor =
                ArgumentCaptor.forClass(NotificationAttempt.class);
        verify(attemptRepository, times(3)).save(attemptCaptor.capture());

        NotificationAttempt resumedSmsAttempt = attemptCaptor.getAllValues().stream()
                .filter(a -> a.getNotification().getChannel() == NotificationChannel.SMS)
                .findFirst()
                .orElseThrow();
        assertEquals(2, resumedSmsAttempt.getAttemptNumber());
        assertEquals("SUCCESS", resumedSmsAttempt.getOutcome());
        assertEquals(NotificationStatus.SENT, pendingSms.getStatus());
    }
}