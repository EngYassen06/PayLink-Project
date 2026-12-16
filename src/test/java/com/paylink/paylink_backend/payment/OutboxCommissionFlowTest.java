package com.paylink.paylink_backend.payment;

import com.paylink.paylink_backend.common.entity.OutboxEvent;
import com.paylink.paylink_backend.common.entity.Payment;
import com.paylink.paylink_backend.common.event.PaymentCompletedEvent;
import com.paylink.paylink_backend.payment.repository.OutboxEventRepository;
import com.paylink.paylink_backend.payment.repository.PaymentRepository;
import com.paylink.paylink_backend.payment.service.OutboxEventPublisher;
import com.paylink.paylink_backend.payment.service.OutboxEventWorker;
import com.paylink.paylink_backend.wallet.WalletService;

import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class OutboxCommissionFlowTest {

    @Test
    void publishPendingEvents_bothPublishesOutboxAndCreditsCommissionForSamePayment() {
        try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext()) {
            OutboxEventRepository outboxRepo = mock(OutboxEventRepository.class);
            PaymentRepository paymentRepo = mock(PaymentRepository.class);
            WalletService walletService = mock(WalletService.class);
            ObjectMapper objectMapper = JsonMapper.builder().build();

            CommissionOutboxProcessor commissionProcessor =
                    new CommissionOutboxProcessor(paymentRepo, walletService);
            context.registerBean(CommissionOutboxProcessor.class, () -> commissionProcessor);
            context.refresh();

            OutboxEventPublisher publisher =
                    new OutboxEventPublisher(outboxRepo, context, objectMapper);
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

            verify(walletService).creditCommission(
                    2L,
                    new BigDecimal("1.0000"),
                    "PAY-123"
            );
            assertEquals("PUBLISHED", outboxEvent.getStatus());
            assertNotNull(outboxEvent.getPublishedAt());
            verify(outboxRepo).save(outboxEvent);
        }
    }

    @Test
    void publishPendingEvents_whenCommissionCreditFails_keepsOutboxPendingForRetry() {
        try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext()) {
            OutboxEventRepository outboxRepo = mock(OutboxEventRepository.class);
            PaymentRepository paymentRepo = mock(PaymentRepository.class);
            WalletService walletService = mock(WalletService.class);
            ObjectMapper objectMapper = JsonMapper.builder().build();

            CommissionOutboxProcessor commissionProcessor =
                    new CommissionOutboxProcessor(paymentRepo, walletService);
            context.registerBean(CommissionOutboxProcessor.class, () -> commissionProcessor);
            context.refresh();

            OutboxEventPublisher publisher =
                    new OutboxEventPublisher(outboxRepo, context, objectMapper);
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

            assertEquals("PENDING", outboxEvent.getStatus());
            assertNull(outboxEvent.getPublishedAt());
            verify(outboxRepo, never()).save(any());
        }
    }
}
