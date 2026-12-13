package com.paylink.paylink_backend.common;

import com.paylink.paylink_backend.common.event.PaymentCompletedEvent;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.amqp.support.converter.MessageConverter;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RabbitMqConfigTest {

    private final RabbitMqConfig config = new RabbitMqConfig();

    @Test
    void shouldConfigureDurableExchangesQueuesAndExplicitBindings() {
        TopicExchange exchange = config.paylinkEventsExchange();
        DirectExchange dlx = config.paylinkEventsDeadLetterExchange();

        Queue reconciliationQueue = config.reconciliationPaymentQueue();
        Queue reconciliationDlq = config.reconciliationPaymentDeadLetterQueue();
        Queue notificationQueue = config.notificationPaymentQueue();
        Queue notificationDlq = config.notificationPaymentDeadLetterQueue();

        assertEquals(RabbitMqConfig.PAYLINK_EVENTS_EXCHANGE, exchange.getName());
        assertTrue(exchange.isDurable());
        assertEquals(RabbitMqConfig.PAYLINK_EVENTS_DLX, dlx.getName());
        assertTrue(dlx.isDurable());

        assertEquals(RabbitMqConfig.RECONCILIATION_PAYMENT_QUEUE, reconciliationQueue.getName());
        assertTrue(reconciliationQueue.isDurable());
        assertEquals(
                RabbitMqConfig.PAYLINK_EVENTS_DLX,
                reconciliationQueue.getArguments().get("x-dead-letter-exchange")
        );
        assertEquals(
                RabbitMqConfig.RECONCILIATION_PAYMENT_DLQ,
                reconciliationQueue.getArguments().get("x-dead-letter-routing-key")
        );

        assertEquals(RabbitMqConfig.NOTIFICATION_PAYMENT_QUEUE, notificationQueue.getName());
        assertTrue(notificationQueue.isDurable());
        assertEquals(
                RabbitMqConfig.PAYLINK_EVENTS_DLX,
                notificationQueue.getArguments().get("x-dead-letter-exchange")
        );
        assertEquals(
                RabbitMqConfig.NOTIFICATION_PAYMENT_DLQ,
                notificationQueue.getArguments().get("x-dead-letter-routing-key")
        );

        List<Binding> reconBindings = List.of(
                config.reconciliationPaymentCompletedBinding(reconciliationQueue, exchange),
                config.reconciliationPaymentFailedBinding(reconciliationQueue, exchange)
        );
        assertEquals(
                Set.of(
                        RabbitMqConfig.PAYMENT_COMPLETED_ROUTING_KEY,
                        RabbitMqConfig.PAYMENT_FAILED_ROUTING_KEY
                ),
                Set.of(
                        reconBindings.get(0).getRoutingKey(),
                        reconBindings.get(1).getRoutingKey()
                )
        );

        List<Binding> notifBindings = List.of(
                config.notificationPaymentCompletedBinding(notificationQueue, exchange),
                config.notificationPaymentFailedBinding(notificationQueue, exchange)
        );
        assertEquals(
                Set.of(
                        RabbitMqConfig.PAYMENT_COMPLETED_ROUTING_KEY,
                        RabbitMqConfig.PAYMENT_FAILED_ROUTING_KEY
                ),
                Set.of(
                        notifBindings.get(0).getRoutingKey(),
                        notifBindings.get(1).getRoutingKey()
                )
        );

        Binding reconDlqBinding = config.reconciliationPaymentDlqBinding(reconciliationDlq, dlx);
        Binding notifDlqBinding = config.notificationPaymentDlqBinding(notificationDlq, dlx);
        assertEquals(RabbitMqConfig.RECONCILIATION_PAYMENT_DLQ, reconDlqBinding.getRoutingKey());
        assertEquals(RabbitMqConfig.NOTIFICATION_PAYMENT_DLQ, notifDlqBinding.getRoutingKey());
    }

    @Test
    void shouldRoundTripPaymentCompletedEventWithBigDecimal() {
        MessageConverter converter = config.jacksonJsonMessageConverter();
        PaymentCompletedEvent original = new PaymentCompletedEvent(
                1001L,
                42L,
                "ELEC_CAIRO",
                new BigDecimal("150.50"),
                new BigDecimal("2.50"),
                "BILLER-REF-99",
                Instant.parse("2026-12-04T20:00:00Z"),
                null,
                null
        );

        Message message = converter.toMessage(original, new MessageProperties());
        Object restored = converter.fromMessage(message);

        assertEquals(original, restored);
    }
}