package com.paylink.paylink_backend.notification.messaging;

import com.paylink.paylink_backend.common.RabbitMqConfig;
import com.paylink.paylink_backend.common.event.PaymentCompletedEvent;
import com.paylink.paylink_backend.common.event.PaymentFailedEvent;
import com.paylink.paylink_backend.notification.service.NotificationService;
import org.springframework.amqp.rabbit.annotation.RabbitHandler;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;

@Component
@RabbitListener(queues = RabbitMqConfig.NOTIFICATION_PAYMENT_QUEUE)
public class NotificationEventConsumer {

    private final NotificationService notificationService;

    public NotificationEventConsumer(NotificationService notificationService) {
        this.notificationService = notificationService;
    }

    @RabbitHandler
    public void onPaymentCompleted(PaymentCompletedEvent event) {
        throw new UnsupportedOperationException("Not implemented yet");
    }

    @RabbitHandler
    public void onPaymentFailed(PaymentFailedEvent event) {
        throw new UnsupportedOperationException("Not implemented yet");
    }
}