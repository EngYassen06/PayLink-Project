package com.paylink.paylink_backend.payment;

import com.paylink.paylink_backend.common.entity.Payment;
import com.paylink.paylink_backend.common.event.PaymentCompletedEvent;
import com.paylink.paylink_backend.common.exception.ResourceNotFoundException;
import com.paylink.paylink_backend.payment.repository.PaymentRepository;
import com.paylink.paylink_backend.wallet.WalletService;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CommissionOutboxProcessorTest {

    @Mock
    private PaymentRepository paymentRepository;

    @Mock
    private WalletService walletService;

    private CommissionOutboxProcessor processor;

    @BeforeEach
    void setUp() {
        processor = new CommissionOutboxProcessor(paymentRepository, walletService);
    }

    @Test
    void onPaymentCompleted_withAgent_creditsCommission() {
        Payment payment = new Payment();
        payment.setId(100L);
        payment.setPaymentReference("PAY-123");

        PaymentCompletedEvent event = new PaymentCompletedEvent(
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

        when(paymentRepository.findById(100L)).thenReturn(Optional.of(payment));

        processor.onPaymentCompleted(event);

        verify(walletService).creditCommission(
                2L,
                new BigDecimal("1.0000"),
                "PAY-123"
        );
    }

    @Test
    void onPaymentCompleted_withoutAgent_doesNotCreditCommission() {
        PaymentCompletedEvent event = new PaymentCompletedEvent(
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

        processor.onPaymentCompleted(event);

        verifyNoInteractions(paymentRepository);
        verify(walletService, never()).creditCommission(
                anyLong(), any(BigDecimal.class), anyString()
        );
    }

    @Test
    void onPaymentCompleted_whenCommissionCreditFails_propagatesException() {
        Payment payment = new Payment();
        payment.setId(102L);
        payment.setPaymentReference("PAY-789");

        PaymentCompletedEvent event = new PaymentCompletedEvent(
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

        when(paymentRepository.findById(102L)).thenReturn(Optional.of(payment));
        doThrow(new RuntimeException("Wallet unavailable"))
                .when(walletService)
                .creditCommission(2L, new BigDecimal("1.0000"), "PAY-789");

        assertThrows(RuntimeException.class, () -> processor.onPaymentCompleted(event));
    }

    @Test
    void onPaymentCompleted_whenPaymentNotFound_throwsResourceNotFoundException() {
        PaymentCompletedEvent event = new PaymentCompletedEvent(
                999L,
                1L,
                "ELECTRO",
                new BigDecimal("350.00"),
                new BigDecimal("2.50"),
                "BILLER-999",
                Instant.now(),
                2L,
                new BigDecimal("1.0000")
        );

        when(paymentRepository.findById(999L)).thenReturn(Optional.empty());

        assertThrows(ResourceNotFoundException.class, () -> processor.onPaymentCompleted(event));
        verifyNoInteractions(walletService);
    }
}