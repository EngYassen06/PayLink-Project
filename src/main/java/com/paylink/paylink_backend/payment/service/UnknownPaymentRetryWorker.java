package com.paylink.paylink_backend.payment.service;

import com.paylink.paylink_backend.common.entity.Payment;
import com.paylink.paylink_backend.integration.BillerAdapter;
import com.paylink.paylink_backend.payment.repository.PaymentRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.List;

@Slf4j
@Component
@RequiredArgsConstructor
public class UnknownPaymentRetryWorker {

    private final PaymentRepository paymentRepository;
    private final UnknownPaymentRetryService unknownPaymentRetryService;

    @Scheduled(
            fixedDelayString = "${payment.retry.poll-ms:30000}",
            initialDelayString = "${payment.retry.initial-delay-ms:0}"
    )
    public void retryUnknownPayments() {
        List<Payment> duePayments = paymentRepository
                .findByStatusInAndNextActionAtLessThanEqual(
                        List.of("Unknown", "SentToBiller"), Instant.now());

        for (Payment payment : duePayments) {
            try {
                BillerAdapter.BillerPayResponse response = unknownPaymentRetryService.queryBiller(payment.getId());
                unknownPaymentRetryService.applyResult(payment.getId(), response);
            } catch (Exception e) {
                log.error("Failed to reconcile payment {} in status {}", payment.getId(), payment.getStatus(), e);
                try {
                    unknownPaymentRetryService.recordFailedAttempt(payment.getId());
                } catch (Exception recordEx) {
                    log.error("Failed to record failed retry attempt for payment {}", payment.getId(), recordEx);
                }
            }
        }
    }
}