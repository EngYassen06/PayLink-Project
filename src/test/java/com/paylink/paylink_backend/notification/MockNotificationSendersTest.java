package com.paylink.paylink_backend.notification;

import com.paylink.paylink_backend.common.entity.NotificationChannel;
import com.paylink.paylink_backend.notification.provider.MockEmailSender;
import com.paylink.paylink_backend.notification.provider.MockPushSender;
import com.paylink.paylink_backend.notification.provider.MockSmsSender;
import com.paylink.paylink_backend.notification.provider.NotificationDeliveryException;
import com.paylink.paylink_backend.notification.provider.NotificationMessage;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class MockNotificationSendersTest {

    private final NotificationMessage sampleMessage = new NotificationMessage(
            1,
            "+201001234567",
            "sara@paylink.eg",
            "PAYMENT_COMPLETED",
            "PayLink Payment Completed",
            "Your payment succeeded."
    );

    @Test
    void mockSenders_deliverSuccessfullyWhenFailureSimulationDisabled() {
        MockSmsSender smsSender = new MockSmsSender(false);
        MockPushSender pushSender = new MockPushSender(false);
        MockEmailSender emailSender = new MockEmailSender(false);

        assertEquals(NotificationChannel.SMS, smsSender.channel());
        assertEquals(NotificationChannel.PUSH, pushSender.channel());
        assertEquals(NotificationChannel.EMAIL, emailSender.channel());

        assertDoesNotThrow(() -> smsSender.send(sampleMessage));
        assertDoesNotThrow(() -> pushSender.send(sampleMessage));
        assertDoesNotThrow(() -> emailSender.send(sampleMessage));
    }

    @Test
    void mockSenders_throwDeliveryExceptionWhenFailureSimulationEnabled() {
        MockSmsSender smsSender = new MockSmsSender(true);
        MockPushSender pushSender = new MockPushSender(true);
        MockEmailSender emailSender = new MockEmailSender(true);

        assertThrows(NotificationDeliveryException.class, () -> smsSender.send(sampleMessage));
        assertThrows(NotificationDeliveryException.class, () -> pushSender.send(sampleMessage));
        assertThrows(NotificationDeliveryException.class, () -> emailSender.send(sampleMessage));
    }
}