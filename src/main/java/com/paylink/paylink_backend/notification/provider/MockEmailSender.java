package com.paylink.paylink_backend.notification.provider;

import com.paylink.paylink_backend.common.entity.NotificationChannel;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class MockEmailSender implements NotificationSender {

    private static final Logger log = LoggerFactory.getLogger(MockEmailSender.class);

    private final boolean simulateFailure;

    public MockEmailSender(
            @Value("${notification.mock.email.fail:false}") boolean simulateFailure) {
        this.simulateFailure = simulateFailure;
    }

    @Override
    public NotificationChannel channel() {
        return NotificationChannel.EMAIL;
    }

    @Override
    public void send(NotificationMessage message) {
        if (simulateFailure) {
            throw new NotificationDeliveryException("Mock Email provider is unavailable");
        }
        log.info("[MOCK EMAIL] to={} subject=\"{}\" body=\"{}\"",
                message.recipientEmail(),
                message.subject(),
                message.body());
    }
}