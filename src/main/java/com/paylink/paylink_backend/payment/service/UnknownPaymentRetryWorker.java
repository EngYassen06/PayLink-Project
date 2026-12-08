package com.paylink.paylink_backend.payment.service;

import com.paylink.paylink_backend.common.entity.Payment;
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

    @Scheduled(fixedDelayString = "${payment.retry.poll-ms:30000}")
    public void retryUnknownPayments() {
        List<Payment> duePayments = paymentRepository
                .findByStatusAndNextActionAtLessThanEqual("Unknown", Instant.now());

        for (Payment payment : duePayments) {
            try {
                unknownPaymentRetryService.retry(payment.getId());
            } catch (Exception e) {
                log.error("Failed to retry Unknown payment {}", payment.getId(), e);
            }
        }
    }
}