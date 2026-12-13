package com.paylink.paylink_backend.payment;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.paylink.paylink_backend.common.entity.OutboxEvent;
import com.paylink.paylink_backend.common.entity.Payment;
import com.paylink.paylink_backend.common.event.PaymentCompletedEvent;
import com.paylink.paylink_backend.payment.repository.OutboxEventRepository;
import com.paylink.paylink_backend.wallet.WalletService;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class CommissionOutboxProcessorTest {

    @Mock
    private OutboxEventRepository outboxEventRepository;

    @Mock
    private WalletService walletService;

    private CommissionOutboxProcessor processor;
    private ObjectMapper objectMapper;

    @BeforeEach
    void setUp() {
        objectMapper = new ObjectMapper()
                .findAndRegisterModules();

        processor = new CommissionOutboxProcessor(
                outboxEventRepository,
                walletService,
                objectMapper
        );
    }

    @Test
    void processPendingEvents_withAgent_creditsCommission() throws Exception {

        Payment payment = new Payment();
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

        OutboxEvent event = new OutboxEvent();
        event.setId(1L);
        event.setPayment(payment);
        event.setEventType("PAYMENT_COMPLETED");
        event.setStatus("PENDING");
        event.setPayload(objectMapper.writeValueAsString(payload));

        when(outboxEventRepository.findByEventTypeAndStatus(
                "PAYMENT_COMPLETED", "PENDING"
        )).thenReturn(List.of(event));

        processor.processPendingCommissionEvents();

        verify(walletService).creditCommission(
                2L,
                new BigDecimal("1.0000"),
                "PAY-123"
        );

        assertEquals("PROCESSED", event.getStatus());
        verify(outboxEventRepository).save(event);
    }

    @Test
    void processPendingEvents_withoutAgent_doesNotCreditCommission() throws Exception {

        Payment payment = new Payment();
        payment.setPaymentReference("PAY-456");

        PaymentCompletedEvent payload = new PaymentCompletedEvent(
                101L,
                1L,
                "ELECTRO",
                new BigDecimal("350.00"),
                new BigDecimal("2.50"),
                "BILLER-456",
                Instant.now(),
                null,
                null
        );

        OutboxEvent event = new OutboxEvent();
        event.setId(2L);
        event.setPayment(payment);
        event.setEventType("PAYMENT_COMPLETED");
        event.setStatus("PENDING");
        event.setPayload(objectMapper.writeValueAsString(payload));

        when(outboxEventRepository.findByEventTypeAndStatus(
                "PAYMENT_COMPLETED", "PENDING"
        )).thenReturn(List.of(event));

        processor.processPendingCommissionEvents();

        verify(walletService, never()).creditCommission(
                anyLong(), any(BigDecimal.class), anyString()
        );

        assertEquals("PROCESSED", event.getStatus());
        verify(outboxEventRepository).save(event);
    }

    @Test
    void processPendingEvents_whenCommissionCreditFails_keepsEventPending() throws Exception {

        Payment payment = new Payment();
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

        OutboxEvent event = new OutboxEvent();
        event.setId(3L);
        event.setPayment(payment);
        event.setEventType("PAYMENT_COMPLETED");
        event.setStatus("PENDING");
        event.setPayload(objectMapper.writeValueAsString(payload));

        when(outboxEventRepository.findByEventTypeAndStatus(
                "PAYMENT_COMPLETED", "PENDING"
        )).thenReturn(List.of(event));

        doThrow(new RuntimeException("Wallet unavailable"))
                .when(walletService)
                .creditCommission(2L, new BigDecimal("1.0000"), "PAY-789");

        processor.processPendingCommissionEvents();

        assertEquals("PENDING", event.getStatus());
        verify(outboxEventRepository, never()).save(event);
    }
}