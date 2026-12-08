package com.paylink.paylink_backend.reconciliation.messaging;

import com.paylink.paylink_backend.common.RabbitMqConfig;
import com.paylink.paylink_backend.common.event.PaymentCompletedEvent;
import com.paylink.paylink_backend.common.event.PaymentFailedEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.rabbit.annotation.RabbitHandler;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;

import java.util.Collections;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

@Component
@RabbitListener(queues = RabbitMqConfig.RECONCILIATION_PAYMENT_QUEUE)
public class PaymentEventConsumer {

    private static final Logger log = LoggerFactory.getLogger(PaymentEventConsumer.class);

    private final Map<String, String> observedPaymentOutcomes = new ConcurrentHashMap<>();

    @RabbitHandler
    public void onPaymentCompleted(PaymentCompletedEvent event) {
        if (event == null || event.paymentId() == null) {
            return;
        }
        String key = "COMPLETED:" + event.paymentId();
        String previous = observedPaymentOutcomes.putIfAbsent(key, "COMPLETED");
        if (previous != null) {
            log.debug("Ignoring duplicate PaymentCompletedEvent for paymentId={}", event.paymentId());
            return;
        }
        log.info(
                "Reconciliation recorded completed payment event: paymentId={}, billerCode={}, amount={}",
                event.paymentId(),
                event.billerCode(),
                event.amount()
        );
    }

    @RabbitHandler
    public void onPaymentFailed(PaymentFailedEvent event) {
        if (event == null || event.paymentId() == null) {
            return;
        }
        String key = "FAILED:" + event.paymentId();
        String previous = observedPaymentOutcomes.putIfAbsent(key, "FAILED");
        if (previous != null) {
            log.debug("Ignoring duplicate PaymentFailedEvent for paymentId={}", event.paymentId());
            return;
        }
        log.info(
                "Reconciliation recorded failed payment event: paymentId={}, billerCode={}, reason={}",
                event.paymentId(),
                event.billerCode(),
                event.reason()
        );
    }

    public Set<String> getProcessedEventKeys() {
        return Collections.unmodifiableSet(observedPaymentOutcomes.keySet());
    }
}