package com.paylink.paylink_backend.common;

import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.amqp.support.converter.MessageConverter;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RabbitMqConfigTest {

    private final RabbitMqConfig config = new RabbitMqConfig();

    @Test
    void shouldConfigureDurableTopicExchangeAndQueues() {
        TopicExchange exchange = config.paylinkEventsExchange();
        Queue reconciliationQueue = config.reconciliationPaymentQueue();
        Queue notificationQueue = config.notificationPaymentQueue();

        assertEquals(RabbitMqConfig.PAYLINK_EVENTS_EXCHANGE, exchange.getName());
        assertTrue(exchange.isDurable());

        assertEquals(RabbitMqConfig.RECONCILIATION_PAYMENT_QUEUE, reconciliationQueue.getName());
        assertTrue(reconciliationQueue.isDurable());

        assertEquals(RabbitMqConfig.NOTIFICATION_PAYMENT_QUEUE, notificationQueue.getName());
        assertTrue(notificationQueue.isDurable());

        Binding reconBinding = config.reconciliationPaymentBinding(reconciliationQueue, exchange);
        Binding notifBinding = config.notificationPaymentBinding(notificationQueue, exchange);

        assertEquals(RabbitMqConfig.PAYMENT_ALL_ROUTING_KEY, reconBinding.getRoutingKey());
        assertEquals(RabbitMqConfig.PAYMENT_ALL_ROUTING_KEY, notifBinding.getRoutingKey());
    }

    @Test
    void shouldConvertPayloadToAndFromJson() {
        MessageConverter converter = config.jacksonJsonMessageConverter();
        Map<String, Object> payload = Map.of("paymentRef", "PAY-1001", "status", "COMPLETED");

        Message message = converter.toMessage(payload, new MessageProperties());
        assertNotNull(message.getBody());

        Object restored = converter.fromMessage(message);
        assertNotNull(restored);
    }
}