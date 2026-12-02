package com.paylink.paylink_backend.common;

import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.amqp.rabbit.connection.ConnectionFactory;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.amqp.support.converter.JacksonJsonMessageConverter;
import org.springframework.amqp.support.converter.MessageConverter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class RabbitMqConfig {

    public static final String PAYLINK_EVENTS_EXCHANGE = "paylink.events.exchange";
    public static final String RECONCILIATION_PAYMENT_QUEUE = "reconciliation.payment.queue";
    public static final String NOTIFICATION_PAYMENT_QUEUE = "notification.payment.queue";

    public static final String PAYMENT_COMPLETED_ROUTING_KEY = "payment.completed";
    public static final String PAYMENT_FAILED_ROUTING_KEY = "payment.failed";
    public static final String PAYMENT_ALL_ROUTING_KEY = "payment.*";

    @Bean
    public TopicExchange paylinkEventsExchange() {
        return new TopicExchange(PAYLINK_EVENTS_EXCHANGE, true, false);
    }

    @Bean
    public Queue reconciliationPaymentQueue() {
        return new Queue(RECONCILIATION_PAYMENT_QUEUE, true);
    }

    @Bean
    public Queue notificationPaymentQueue() {
        return new Queue(NOTIFICATION_PAYMENT_QUEUE, true);
    }

    @Bean
    public Binding reconciliationPaymentBinding(
            Queue reconciliationPaymentQueue,
            TopicExchange paylinkEventsExchange) {
        return BindingBuilder.bind(reconciliationPaymentQueue)
                .to(paylinkEventsExchange)
                .with(PAYMENT_ALL_ROUTING_KEY);
    }

    @Bean
    public Binding notificationPaymentBinding(
            Queue notificationPaymentQueue,
            TopicExchange paylinkEventsExchange) {
        return BindingBuilder.bind(notificationPaymentQueue)
                .to(paylinkEventsExchange)
                .with(PAYMENT_ALL_ROUTING_KEY);
    }

    @Bean
    public MessageConverter jacksonJsonMessageConverter() {
        return new JacksonJsonMessageConverter();
    }

    @Bean
    public RabbitTemplate rabbitTemplate(
            ConnectionFactory connectionFactory,
            MessageConverter jacksonJsonMessageConverter) {
        RabbitTemplate template = new RabbitTemplate(connectionFactory);
        template.setMessageConverter(jacksonJsonMessageConverter);
        return template;
    }
}