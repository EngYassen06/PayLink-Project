package com.paylink.paylink_backend.payment;

import com.paylink.paylink_backend.common.RabbitMqConfig;
import com.paylink.paylink_backend.common.entity.OutboxEvent;
import com.paylink.paylink_backend.common.entity.Payment;
import com.paylink.paylink_backend.common.event.PaymentCompletedEvent;
import com.paylink.paylink_backend.payment.repository.OutboxEventRepository;
import com.paylink.paylink_backend.payment.repository.PaymentRepository;
import com.paylink.paylink_backend.payment.service.OutboxEventPublisher;
import com.paylink.paylink_backend.payment.service.OutboxEventWorker;
import com.paylink.paylink_backend.wallet.WalletService;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.amqp.AmqpException;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class OutboxCommissionFlowTest {

    @Test
    void publishPendingEvents_publishesToRabbitMqAndCreditsCommissionForSamePayment() {
        OutboxEventRepository outboxRepo = mock(OutboxEventRepository.class);
        PaymentRepository paymentRepo = mock(PaymentRepository.class);
        WalletService walletService = mock(WalletService.class);
        RabbitTemplate rabbitTemplate = mock(RabbitTemplate.class);
        ObjectMapper objectMapper = JsonMapper.builder().build();

        CommissionOutboxProcessor commissionProcessor =
                new CommissionOutboxProcessor(paymentRepo, walletService);
        OutboxEventPublisher publisher =
                new OutboxEventPublisher(outboxRepo, rabbitTemplate, objectMapper);
        OutboxEventWorker worker = new OutboxEventWorker(outboxRepo, publisher);

        Payment payment = new Payment();
        payment.setId(100L);
        payment.setPaymentReference("PAY-123");

        PaymentCompletedEvent payload = new PaymentCompletedEvent(
                100L,
                1L,
                "ELECTRO",
                new BigDecimal("350.00"),
                new BigDecimal("2.50"),
                "BILLER-123",
                Instant.now(),
                2L,
                new BigDecimal("1.0000")
        );

        OutboxEvent outboxEvent = new OutboxEvent();
        outboxEvent.setId(10L);
        outboxEvent.setPayment(payment);
        outboxEvent.setEventType("PAYMENT_COMPLETED");
        outboxEvent.setStatus("PENDING");
        outboxEvent.setPayload(objectMapper.writeValueAsString(payload));
        outboxEvent.setCreatedAt(Instant.now());

        when(outboxRepo.findTop100ByStatusOrderByCreatedAtAsc("PENDING"))
                .thenReturn(List.of(outboxEvent));
        when(outboxRepo.findByIdForUpdate(10L))
                .thenReturn(Optional.of(outboxEvent));
        when(paymentRepo.findById(100L))
                .thenReturn(Optional.of(payment));

        worker.publishPendingEvents();

        ArgumentCaptor<PaymentCompletedEvent> eventCaptor =
                ArgumentCaptor.forClass(PaymentCompletedEvent.class);
        verify(rabbitTemplate).convertAndSend(
                eq(RabbitMqConfig.PAYLINK_EVENTS_EXCHANGE),
                eq(RabbitMqConfig.PAYMENT_COMPLETED_ROUTING_KEY),
                eventCaptor.capture()
        );
        assertEquals("PUBLISHED", outboxEvent.getStatus());
        assertNotNull(outboxEvent.getPublishedAt());
        verify(outboxRepo).save(outboxEvent);

        // Simulate RabbitMQ delivering the published event to CommissionOutboxProcessor
        commissionProcessor.onPaymentCompleted(eventCaptor.getValue());

        verify(walletService).creditCommission(
                2L,
                new BigDecimal("1.0000"),
                "PAY-123"
        );
    }

    @Test
    void publishPendingEvents_whenCommissionCreditFails_doesNotBlockOutboxPublication() {
        OutboxEventRepository outboxRepo = mock(OutboxEventRepository.class);
        PaymentRepository paymentRepo = mock(PaymentRepository.class);
        WalletService walletService = mock(WalletService.class);
        RabbitTemplate rabbitTemplate = mock(RabbitTemplate.class);
        ObjectMapper objectMapper = JsonMapper.builder().build();

        CommissionOutboxProcessor commissionProcessor =
                new CommissionOutboxProcessor(paymentRepo, walletService);
        OutboxEventPublisher publisher =
                new OutboxEventPublisher(outboxRepo, rabbitTemplate, objectMapper);
        OutboxEventWorker worker = new OutboxEventWorker(outboxRepo, publisher);

        Payment payment = new Payment();
        payment.setId(102L);
        payment.setPaymentReference("PAY-789");

        PaymentCompletedEvent payload = new PaymentCompletedEvent(
                102L,
                1L,
                "ELECTRO",
                new BigDecimal("350.00"),
                new BigDecimal("2.50"),
                "BILLER-789",
                Instant.now(),
                2L,
                new BigDecimal("1.0000")
        );

        OutboxEvent outboxEvent = new OutboxEvent();
        outboxEvent.setId(11L);
        outboxEvent.setPayment(payment);
        outboxEvent.setEventType("PAYMENT_COMPLETED");
        outboxEvent.setStatus("PENDING");
        outboxEvent.setPayload(objectMapper.writeValueAsString(payload));
        outboxEvent.setCreatedAt(Instant.now());

        when(outboxRepo.findTop100ByStatusOrderByCreatedAtAsc("PENDING"))
                .thenReturn(List.of(outboxEvent));
        when(outboxRepo.findByIdForUpdate(11L))
                .thenReturn(Optional.of(outboxEvent));
        when(paymentRepo.findById(102L))
                .thenReturn(Optional.of(payment));
        doThrow(new RuntimeException("Wallet unavailable"))
                .when(walletService)
                .creditCommission(2L, new BigDecimal("1.0000"), "PAY-789");

        worker.publishPendingEvents();

        ArgumentCaptor<PaymentCompletedEvent> eventCaptor =
                ArgumentCaptor.forClass(PaymentCompletedEvent.class);
        verify(rabbitTemplate).convertAndSend(
                eq(RabbitMqConfig.PAYLINK_EVENTS_EXCHANGE),
                eq(RabbitMqConfig.PAYMENT_COMPLETED_ROUTING_KEY),
                eventCaptor.capture()
        );
        assertEquals("PUBLISHED", outboxEvent.getStatus());
        assertNotNull(outboxEvent.getPublishedAt());
        verify(outboxRepo).save(outboxEvent);

        // Commission failure happens independently in the RabbitMQ consumer (handled by broker retry/DLQ)
        assertThrows(RuntimeException.class,
                () -> commissionProcessor.onPaymentCompleted(eventCaptor.getValue()));
    }

    @Test
    void publishPendingEvents_whenBrokerUnavailable_keepsOutboxPendingForRetry() {
        OutboxEventRepository outboxRepo = mock(OutboxEventRepository.class);
        RabbitTemplate rabbitTemplate = mock(RabbitTemplate.class);
        ObjectMapper objectMapper = JsonMapper.builder().build();

        OutboxEventPublisher publisher =
                new OutboxEventPublisher(outboxRepo, rabbitTemplate, objectMapper);
        OutboxEventWorker worker = new OutboxEventWorker(outboxRepo, publisher);

        Payment payment = new Payment();
        payment.setId(103L);
        payment.setPaymentReference("PAY-999");

        PaymentCompletedEvent payload = new PaymentCompletedEvent(
                103L,
                1L,
                "ELECTRO",
                new BigDecimal("350.00"),
                new BigDecimal("2.50"),
                "BILLER-999",
                Instant.now(),
                2L,
                new BigDecimal("1.0000")
        );

        OutboxEvent outboxEvent = new OutboxEvent();
        outboxEvent.setId(12L);
        outboxEvent.setPayment(payment);
        outboxEvent.setEventType("PAYMENT_COMPLETED");
        outboxEvent.setStatus("PENDING");
        outboxEvent.setPayload(objectMapper.writeValueAsString(payload));
        outboxEvent.setCreatedAt(Instant.now());

        when(outboxRepo.findTop100ByStatusOrderByCreatedAtAsc("PENDING"))
                .thenReturn(List.of(outboxEvent));
        when(outboxRepo.findByIdForUpdate(12L))
                .thenReturn(Optional.of(outboxEvent));
        doThrow(new AmqpException("Broker unavailable"))
                .when(rabbitTemplate)
                .convertAndSend(
                        eq(RabbitMqConfig.PAYLINK_EVENTS_EXCHANGE),
                        eq(RabbitMqConfig.PAYMENT_COMPLETED_ROUTING_KEY),
                        any(PaymentCompletedEvent.class)
                );

        worker.publishPendingEvents();

        assertEquals("PENDING", outboxEvent.getStatus());
        assertNull(outboxEvent.getPublishedAt());
        verify(outboxRepo, never()).save(any());
    }
}