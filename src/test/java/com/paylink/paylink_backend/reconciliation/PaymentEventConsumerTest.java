package com.paylink.paylink_backend.reconciliation;

import com.paylink.paylink_backend.common.event.PaymentCompletedEvent;
import com.paylink.paylink_backend.common.event.PaymentFailedEvent;
import com.paylink.paylink_backend.reconciliation.messaging.PaymentEventConsumer;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PaymentEventConsumerTest {

    @Test
    void shouldHandlePaymentEventsIdempotently() {
        PaymentEventConsumer consumer = new PaymentEventConsumer();

        PaymentCompletedEvent completedEvent = new PaymentCompletedEvent(
                10L,
                1L,
                "ELEC_CAIRO",
                new BigDecimal("150.00"),
                new BigDecimal("2.00"),
                "REF-10",
                Instant.now(),
                null,
                null
        );
        PaymentFailedEvent failedEvent = new PaymentFailedEvent(
                11L,
                1L,
                "ELEC_CAIRO",
                new BigDecimal("90.00"),
                "BILLER_REFUSED",
                Instant.now()
        );

        consumer.onPaymentCompleted(completedEvent);
        consumer.onPaymentCompleted(completedEvent);
        consumer.onPaymentFailed(failedEvent);

        assertEquals(2, consumer.getProcessedEventKeys().size());
        assertTrue(consumer.getProcessedEventKeys().contains("COMPLETED:10"));
        assertTrue(consumer.getProcessedEventKeys().contains("FAILED:11"));
    }
}