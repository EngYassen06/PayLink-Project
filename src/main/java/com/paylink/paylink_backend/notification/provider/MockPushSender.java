package com.paylink.paylink_backend.notification.provider;

import com.paylink.paylink_backend.common.entity.NotificationChannel;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class MockPushSender implements NotificationSender {

    private static final Logger log = LoggerFactory.getLogger(MockPushSender.class);

    private final boolean simulateFailure;

    public MockPushSender(
            @Value("${notification.mock.push.fail:false}") boolean simulateFailure) {
        this.simulateFailure = simulateFailure;
    }

    @Override
    public NotificationChannel channel() {
        return NotificationChannel.PUSH;
    }

    @Override
    public void send(NotificationMessage message) {
        if (simulateFailure) {
            throw new NotificationDeliveryException("Mock Push provider is unavailable");
        }
        log.info("[MOCK PUSH] userId={} title=\"{}\" body=\"{}\"",
                message.userId(),
                message.subject(),
                message.body());
    }
}