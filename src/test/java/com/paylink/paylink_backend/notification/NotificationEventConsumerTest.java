package com.paylink.paylink_backend.notification;

import com.paylink.paylink_backend.common.event.PaymentCompletedEvent;
import com.paylink.paylink_backend.common.event.PaymentFailedEvent;
import com.paylink.paylink_backend.notification.messaging.NotificationEventConsumer;
import com.paylink.paylink_backend.notification.service.NotificationService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.Instant;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

@ExtendWith(MockitoExtension.class)
class NotificationEventConsumerTest {

    @Mock
    private NotificationService notificationService;

    @InjectMocks
    private NotificationEventConsumer consumer;

    @Test
    void onPaymentCompleted_delegatesToNotificationService() {
        PaymentCompletedEvent event = new PaymentCompletedEvent(
                100L, 1L, "ELECTRO", new BigDecimal("350.00"),
                new BigDecimal("2.50"), "BILLER-100", Instant.now(), null, null
        );

        consumer.onPaymentCompleted(event);

        verify(notificationService).handlePaymentCompleted(event);
    }

    @Test
    void onPaymentFailed_delegatesToNotificationService() {
        PaymentFailedEvent event = new PaymentFailedEvent(
                101L, 1L, "AQUA", new BigDecimal("200.00"),
                "BILLER_REFUSED", Instant.now()
        );

        consumer.onPaymentFailed(event);

        verify(notificationService).handlePaymentFailed(event);
    }

    @Test
    void onNullEvents_doesNotInvokeNotificationService() {
        consumer.onPaymentCompleted(null);
        consumer.onPaymentFailed(null);

        verifyNoInteractions(notificationService);
    }
}