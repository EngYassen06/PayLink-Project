package com.paylink.paylink_backend.notification.provider;

import com.paylink.paylink_backend.common.entity.NotificationChannel;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class MockSmsSender implements NotificationSender {

    private static final Logger log = LoggerFactory.getLogger(MockSmsSender.class);

    private final boolean simulateFailure;

    public MockSmsSender(
            @Value("${notification.mock.sms.fail:false}") boolean simulateFailure) {
        this.simulateFailure = simulateFailure;
    }

    @Override
    public NotificationChannel channel() {
        return NotificationChannel.SMS;
    }

    @Override
    public void send(NotificationMessage message) {
        if (simulateFailure) {
            throw new NotificationDeliveryException("Mock SMS provider is unavailable");
        }
        log.info("[MOCK SMS] to={} event={} body=\"{}\"",
                message.recipientPhone(),
                message.eventType(),
                message.body());
    }
}