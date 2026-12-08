package com.paylink.paylink_backend.payment;

import com.paylink.paylink_backend.common.entity.Biller;
import com.paylink.paylink_backend.common.entity.BillerService;
import com.paylink.paylink_backend.common.entity.OutboxEvent;
import com.paylink.paylink_backend.common.entity.Payment;
import com.paylink.paylink_backend.common.entity.PaymentStatusHistory;
import com.paylink.paylink_backend.common.entity.User;
import com.paylink.paylink_backend.fraud.repository.SystemConfigRepository;
import com.paylink.paylink_backend.integration.BillerGateway;
import com.paylink.paylink_backend.integration.BillerPayResponse;
import com.paylink.paylink_backend.payment.repository.OutboxEventRepository;
import com.paylink.paylink_backend.payment.repository.PaymentRepository;
import com.paylink.paylink_backend.payment.repository.PaymentStatusHistoryRepository;
import com.paylink.paylink_backend.payment.service.UnknownPaymentRetryService;
import com.paylink.paylink_backend.wallet.WalletService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class UnknownPaymentRetryServiceTest {

    @Mock
    private BillerGateway billerGateway;
    @Mock
    private PaymentRepository paymentRepository;
    @Mock
    private PaymentStatusHistoryRepository paymentStatusHistoryRepository;
    @Mock
    private OutboxEventRepository outboxEventRepository;
    @Mock
    private SystemConfigRepository systemConfigRepository;
    @Mock
    private WalletService walletService;
    @Mock
    private ObjectMapper objectMapper;

    @InjectMocks
    private UnknownPaymentRetryService retryService;

    @Test
    void retry_whenBillerReturnsSuccess_completesPaymentCapturesHoldAndRecordsOutbox() {
        Payment payment = buildUnknownPayment(1L, 0);
        BillerPayResponse response = mock(BillerPayResponse.class);
        when(response.status()).thenReturn("SUCCESS");
        when(response.billerReference()).thenReturn("BILLER-REF-123");

        when(paymentRepository.findById(1L)).thenReturn(Optional.of(payment));
        when(billerGateway.checkStatus("ELECTROCO", 1L)).thenReturn(response);
        when(objectMapper.writeValueAsString(any())).thenReturn("{}");

        retryService.retry(1L);

        assertEquals("Completed", payment.getStatus());
        assertEquals("BILLER-REF-123", payment.getBillerReference());
        assertNull(payment.getNextActionAt());

        verify(walletService).captureHold("PAY-REF-1");
        verify(walletService, never()).releaseHold(any());
        verify(paymentStatusHistoryRepository).save(any(PaymentStatusHistory.class));

        ArgumentCaptor<OutboxEvent> outboxCaptor = ArgumentCaptor.forClass(OutboxEvent.class);
        verify(outboxEventRepository).save(outboxCaptor.capture());
        assertEquals("PAYMENT_COMPLETED", outboxCaptor.getValue().getEventType());
    }

    @Test
    void retry_whenBillerReturnsFailed_failsAndRefundsPaymentReleasesHoldAndRecordsOutbox() {
        Payment payment = buildUnknownPayment(2L, 0);
        BillerPayResponse response = mock(BillerPayResponse.class);
        when(response.status()).thenReturn("FAILED");

        when(paymentRepository.findById(2L)).thenReturn(Optional.of(payment));
        when(billerGateway.checkStatus("ELECTROCO", 2L)).thenReturn(response);
        when(objectMapper.writeValueAsString(any())).thenReturn("{}");

        retryService.retry(2L);

        assertEquals("Refunded", payment.getStatus());
        assertEquals("BILLER_REFUSED", payment.getFailureCode());
        assertNull(payment.getNextActionAt());

        verify(walletService).releaseHold("PAY-REF-2");
        verify(walletService, never()).captureHold(any());
        verify(paymentStatusHistoryRepository, times(2)).save(any(PaymentStatusHistory.class));

        ArgumentCaptor<OutboxEvent> outboxCaptor = ArgumentCaptor.forClass(OutboxEvent.class);
        verify(outboxEventRepository).save(outboxCaptor.capture());
        assertEquals("PAYMENT_FAILED", outboxCaptor.getValue().getEventType());
    }

    @Test
    void retry_whenStillUnknownBeforeMaxAttempts_incrementsRetryCountAndSchedulesNextAction() {
        Payment payment = buildUnknownPayment(3L, 0);
        when(paymentRepository.findById(3L)).thenReturn(Optional.of(payment));
        when(billerGateway.checkStatus("ELECTROCO", 3L)).thenThrow(new RuntimeException("Timeout"));
        when(systemConfigRepository.findById(any())).thenReturn(Optional.empty()); // uses defaults: max=3, offsets=[1,5,15]

        Instant before = Instant.now();
        retryService.retry(3L);

        assertEquals("Unknown", payment.getStatus());
        assertEquals(1, payment.getRetryCount());
        assertNotNull(payment.getNextActionAt());
        assertTrue(payment.getNextActionAt().isAfter(before));

        verify(walletService, never()).captureHold(any());
        verify(walletService, never()).releaseHold(any());
        verify(outboxEventRepository, never()).save(any());
        verify(paymentRepository).save(payment);
    }

    @Test
    void retry_whenStillUnknownAtMaxAttempts_clearsNextActionAtAndDoesNotReleaseHold() {
        Payment payment = buildUnknownPayment(4L, 2); // دي المحاولة رقم 3 (max_attempts = 3)
        when(paymentRepository.findById(4L)).thenReturn(Optional.of(payment));
        when(billerGateway.checkStatus("ELECTROCO", 4L)).thenReturn(null);
        when(systemConfigRepository.findById(any())).thenReturn(Optional.empty());

        retryService.retry(4L);

        assertEquals("Unknown", payment.getStatus());
        assertEquals(3, payment.getRetryCount());
        assertNull(payment.getNextActionAt());

        verify(walletService, never()).captureHold(any());
        verify(walletService, never()).releaseHold(any());
        verify(outboxEventRepository, never()).save(any());
        verify(paymentRepository).save(payment);
    }

    @Test
    void retry_whenPaymentIsNoLongerUnknown_doesNothing() {
        Payment payment = buildUnknownPayment(5L, 0);
        payment.setStatus("Completed");
        when(paymentRepository.findById(5L)).thenReturn(Optional.of(payment));

        retryService.retry(5L);

        verifyNoInteractions(billerGateway, walletService, outboxEventRepository, paymentStatusHistoryRepository);
    }

    private Payment buildUnknownPayment(Long id, int retryCount) {
        Biller biller = new Biller();
        biller.setCode("ELECTROCO");

        BillerService service = new BillerService();
        service.setBiller(biller);

        User customer = new User();
        customer.setUserId(100);

        Payment payment = new Payment();
        payment.setId(id);
        payment.setPaymentReference("PAY-REF-" + id);
        payment.setStatus("Unknown");
        payment.setRetryCount(retryCount);
        payment.setNextActionAt(Instant.now().minusSeconds(60));
        payment.setBillAmount(new BigDecimal("100.00"));
        payment.setFeeAmount(new BigDecimal("5.00"));
        payment.setService(service);
        payment.setCustomer(customer);
        return payment;
    }
}