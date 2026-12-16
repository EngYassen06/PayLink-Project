package com.paylink.paylink_backend.common;

import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.amqp.support.converter.JacksonJsonMessageConverter;
import org.springframework.amqp.support.converter.MessageConverter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class RabbitMqConfig {

    public static final String PAYLINK_EVENTS_EXCHANGE = "paylink.events.exchange";
    public static final String PAYLINK_EVENTS_DLX = "paylink.events.dlx";

    public static final String RECONCILIATION_PAYMENT_QUEUE = "reconciliation.payment.queue";
    public static final String RECONCILIATION_PAYMENT_DLQ = "reconciliation.payment.dlq";

    public static final String NOTIFICATION_PAYMENT_QUEUE = "notification.payment.queue";
    public static final String NOTIFICATION_PAYMENT_DLQ = "notification.payment.dlq";

    public static final String COMMISSION_PAYMENT_QUEUE = "commission.payment.queue";
    public static final String COMMISSION_PAYMENT_DLQ = "commission.payment.dlq";

    public static final String PAYMENT_COMPLETED_ROUTING_KEY = "payment.completed";
    public static final String PAYMENT_FAILED_ROUTING_KEY = "payment.failed";

    @Bean
    public TopicExchange paylinkEventsExchange() {
        return new TopicExchange(PAYLINK_EVENTS_EXCHANGE, true, false);
    }

    @Bean
    public DirectExchange paylinkEventsDeadLetterExchange() {
        return new DirectExchange(PAYLINK_EVENTS_DLX, true, false);
    }

    @Bean
    public Queue reconciliationPaymentQueue() {
        return QueueBuilder.durable(RECONCILIATION_PAYMENT_QUEUE)
                .deadLetterExchange(PAYLINK_EVENTS_DLX)
                .deadLetterRoutingKey(RECONCILIATION_PAYMENT_DLQ)
                .build();
    }

    @Bean
    public Queue reconciliationPaymentDeadLetterQueue() {
        return QueueBuilder.durable(RECONCILIATION_PAYMENT_DLQ).build();
    }

    @Bean
    public Queue notificationPaymentQueue() {
        return QueueBuilder.durable(NOTIFICATION_PAYMENT_QUEUE)
                .deadLetterExchange(PAYLINK_EVENTS_DLX)
                .deadLetterRoutingKey(NOTIFICATION_PAYMENT_DLQ)
                .build();
    }

    @Bean
    public Queue notificationPaymentDeadLetterQueue() {
        return QueueBuilder.durable(NOTIFICATION_PAYMENT_DLQ).build();
    }

    @Bean
    public Queue commissionPaymentQueue() {
        return QueueBuilder.durable(COMMISSION_PAYMENT_QUEUE)
                .deadLetterExchange(PAYLINK_EVENTS_DLX)
                .deadLetterRoutingKey(COMMISSION_PAYMENT_DLQ)
                .build();
    }

    @Bean
    public Queue commissionPaymentDeadLetterQueue() {
        return QueueBuilder.durable(COMMISSION_PAYMENT_DLQ).build();
    }

    @Bean
    public Binding reconciliationPaymentCompletedBinding(
            Queue reconciliationPaymentQueue,
            TopicExchange paylinkEventsExchange) {
        return BindingBuilder.bind(reconciliationPaymentQueue)
                .to(paylinkEventsExchange)
                .with(PAYMENT_COMPLETED_ROUTING_KEY);
    }

    @Bean
    public Binding reconciliationPaymentFailedBinding(
            Queue reconciliationPaymentQueue,
            TopicExchange paylinkEventsExchange) {
        return BindingBuilder.bind(reconciliationPaymentQueue)
                .to(paylinkEventsExchange)
                .with(PAYMENT_FAILED_ROUTING_KEY);
    }

    @Bean
    public Binding reconciliationPaymentDlqBinding(
            Queue reconciliationPaymentDeadLetterQueue,
            DirectExchange paylinkEventsDeadLetterExchange) {
        return BindingBuilder.bind(reconciliationPaymentDeadLetterQueue)
                .to(paylinkEventsDeadLetterExchange)
                .with(RECONCILIATION_PAYMENT_DLQ);
    }

    @Bean
    public Binding notificationPaymentCompletedBinding(
            Queue notificationPaymentQueue,
            TopicExchange paylinkEventsExchange) {
        return BindingBuilder.bind(notificationPaymentQueue)
                .to(paylinkEventsExchange)
                .with(PAYMENT_COMPLETED_ROUTING_KEY);
    }

    @Bean
    public Binding notificationPaymentFailedBinding(
            Queue notificationPaymentQueue,
            TopicExchange paylinkEventsExchange) {
        return BindingBuilder.bind(notificationPaymentQueue)
                .to(paylinkEventsExchange)
                .with(PAYMENT_FAILED_ROUTING_KEY);
    }

    @Bean
    public Binding notificationPaymentDlqBinding(
            Queue notificationPaymentDeadLetterQueue,
            DirectExchange paylinkEventsDeadLetterExchange) {
        return BindingBuilder.bind(notificationPaymentDeadLetterQueue)
                .to(paylinkEventsDeadLetterExchange)
                .with(NOTIFICATION_PAYMENT_DLQ);
    }

    @Bean
    public Binding commissionPaymentCompletedBinding(
            Queue commissionPaymentQueue,
            TopicExchange paylinkEventsExchange) {
        return BindingBuilder.bind(commissionPaymentQueue)
                .to(paylinkEventsExchange)
                .with(PAYMENT_COMPLETED_ROUTING_KEY);
    }

    @Bean
    public Binding commissionPaymentDlqBinding(
            Queue commissionPaymentDeadLetterQueue,
            DirectExchange paylinkEventsDeadLetterExchange) {
        return BindingBuilder.bind(commissionPaymentDeadLetterQueue)
                .to(paylinkEventsDeadLetterExchange)
                .with(COMMISSION_PAYMENT_DLQ);
    }

    @Bean
    public MessageConverter jacksonJsonMessageConverter() {
        return new JacksonJsonMessageConverter(
                "com.paylink.paylink_backend.common.event",
                "java.util",
                "java.lang"
        );
    }
}