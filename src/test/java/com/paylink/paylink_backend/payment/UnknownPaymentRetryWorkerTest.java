package com.paylink.paylink_backend.payment;

import com.paylink.paylink_backend.common.entity.Payment;
import com.paylink.paylink_backend.integration.BillerAdapter;
import com.paylink.paylink_backend.payment.repository.PaymentRepository;
import com.paylink.paylink_backend.payment.service.UnknownPaymentRetryService;
import com.paylink.paylink_backend.payment.service.UnknownPaymentRetryWorker;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class UnknownPaymentRetryWorkerTest {

    @Mock
    private PaymentRepository paymentRepository;

    @Mock
    private UnknownPaymentRetryService retryService;

    @InjectMocks
    private UnknownPaymentRetryWorker worker;

    @Test
    void retryUnknownPayments_whenRecordFailedAttemptThrows_continuesBatch() {
        Payment first = new Payment();
        first.setId(1L);
        Payment second = new Payment();
        second.setId(2L);

        BillerAdapter.BillerPayResponse secondResponse = mock(BillerAdapter.BillerPayResponse.class);

        when(paymentRepository.findByStatusInAndNextActionAtLessThanEqual(
                eq(List.of("Unknown", "SentToBiller")), any(Instant.class)))
                .thenReturn(List.of(first, second));
        when(retryService.queryBiller(1L)).thenThrow(new RuntimeException("Primary failure"));
        doThrow(new RuntimeException("DB unavailable")).when(retryService).recordFailedAttempt(1L);
        when(retryService.queryBiller(2L)).thenReturn(secondResponse);

        worker.retryUnknownPayments();

        verify(retryService).recordFailedAttempt(1L);
        verify(retryService).queryBiller(2L);
        verify(retryService).applyResult(2L, secondResponse);
    }
}