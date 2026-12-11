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
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * Idempotent RabbitMQ listener placeholder for payment lifecycle events on
 * {@code reconciliation.payment.queue} (Issue #18).
 * <p>
 * Settlement reconciliation currently compares uploaded biller files directly
 * against the authoritative {@code payment} table. Once the transactional outbox
 * publisher (Issue #10) is wired, this consumer can be extended to persist or
 * project real-time event state if needed.
 */
@Component
@RabbitListener(queues = RabbitMqConfig.RECONCILIATION_PAYMENT_QUEUE)
public class PaymentEventConsumer {

    private static final Logger log = LoggerFactory.getLogger(PaymentEventConsumer.class);
    private static final int MAX_TRACKED_EVENTS = 10_000;

    private final Set<String> observedEventKeys = Collections.synchronizedSet(
            Collections.newSetFromMap(new LinkedHashMap<>(16, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, Boolean> eldest) {
                    return size() > MAX_TRACKED_EVENTS;
                }
            })
    );

    @RabbitHandler
    public void onPaymentCompleted(PaymentCompletedEvent event) {
        if (event == null || event.paymentId() == null) {
            return;
        }
        String key = "COMPLETED:" + event.paymentId();
        if (!observedEventKeys.add(key)) {
            log.debug("Ignoring duplicate PaymentCompletedEvent for paymentId={}", event.paymentId());
            return;
        }
        log.info(
                "Reconciliation observed completed payment event: paymentId={}, billerCode={}, amount={}",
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
        if (!observedEventKeys.add(key)) {
            log.debug("Ignoring duplicate PaymentFailedEvent for paymentId={}", event.paymentId());
            return;
        }
        log.info(
                "Reconciliation observed failed payment event: paymentId={}, billerCode={}, reason={}",
                event.paymentId(),
                event.billerCode(),
                event.reason()
        );
    }

    public Set<String> getProcessedEventKeys() {
        synchronized (observedEventKeys) {
            return Set.copyOf(observedEventKeys);
        }
    }
}