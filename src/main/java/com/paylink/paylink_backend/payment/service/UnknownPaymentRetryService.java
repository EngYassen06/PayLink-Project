package com.paylink.paylink_backend.payment.service;

import com.paylink.paylink_backend.common.entity.OutboxEvent;
import com.paylink.paylink_backend.common.entity.Payment;
import com.paylink.paylink_backend.common.entity.PaymentStatusHistory;
import com.paylink.paylink_backend.common.entity.User;
import com.paylink.paylink_backend.common.exception.ResourceNotFoundException;
import com.paylink.paylink_backend.integration.BillerGateway;
import com.paylink.paylink_backend.integration.BillerPayResponse;
import com.paylink.paylink_backend.common.event.PaymentCompletedEvent;
import com.paylink.paylink_backend.common.event.PaymentFailedEvent;
import com.paylink.paylink_backend.payment.repository.OutboxEventRepository;
import com.paylink.paylink_backend.payment.repository.PaymentRepository;
import com.paylink.paylink_backend.payment.repository.PaymentStatusHistoryRepository;
import com.paylink.paylink_backend.fraud.repository.SystemConfigRepository;
import com.paylink.paylink_backend.payment.state.PaymentStateFactory;
import com.paylink.paylink_backend.wallet.WalletService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Arrays;
import java.util.List;

@Slf4j
@Service
@RequiredArgsConstructor
public class UnknownPaymentRetryService {

    private final BillerGateway billerGateway;
    private final PaymentRepository paymentRepository;
    private final PaymentStatusHistoryRepository paymentStatusHistoryRepository;
    private final OutboxEventRepository outboxEventRepository;
    private final SystemConfigRepository systemConfigRepository;
    private final WalletService walletService;
    private final ObjectMapper objectMapper;

    @Transactional
    public void retry(Long id) {
        Payment payment = paymentRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Payment not found: " + id));

        if (!"Unknown".equals(payment.getStatus())) {
            return;
        }

        BillerPayResponse response = null;
        try {
            response = billerGateway.checkStatus(
                    payment.getService().getBiller().getCode(),
                    payment.getId()
            );
        } catch (Exception ex) {
            log.warn("Retry checkStatus failed/timed out for payment {}: {}", payment.getId(), ex.getMessage());
        }

        if (response != null && "SUCCESS".equals(response.status())) {
            PaymentStateFactory.from(payment.getStatus()).complete(payment);
            payment.setBillerReference(response.billerReference());
            payment.setNextActionAt(null);
            payment.setUpdatedAt(Instant.now());
            paymentRepository.save(payment);
            recordStatusHistory(payment, "Unknown", "Completed", "BILLER_CONFIRMED", null);

            walletService.captureHold(payment.getPaymentReference());
            recordCompletedOutboxEvent(payment);

        } else if (response != null && "FAILED".equals(response.status())) {
            PaymentStateFactory.from(payment.getStatus()).fail(payment);
            payment.setFailureCode("BILLER_REFUSED");
            payment.setNextActionAt(null);
            payment.setUpdatedAt(Instant.now());
            paymentRepository.save(payment);
            recordStatusHistory(payment, "Unknown", "Failed", "BILLER_REFUSED", null);

            walletService.releaseHold(payment.getPaymentReference());

            PaymentStateFactory.from(payment.getStatus()).refund(payment);
            payment.setUpdatedAt(Instant.now());
            paymentRepository.save(payment);
            recordStatusHistory(payment, "Failed", "Refunded", "HOLD_RELEASED", null);
            recordFailedOutboxEvent(payment, "BILLER_REFUSED");

        } else {
            handleStillUnknown(payment);
        }
    }

    private void handleStillUnknown(Payment payment) {
        int maxAttempts = getIntConfig("retry.unknown.max_attempts", 3);
        List<Integer> offsets = getOffsetsConfig("retry.unknown.offsets_minutes", List.of(1, 5, 15));

        int nextRetryCount = payment.getRetryCount() + 1;
        payment.setRetryCount(nextRetryCount);
        payment.setUpdatedAt(Instant.now());

        if (nextRetryCount >= maxAttempts) {
            payment.setNextActionAt(null);
            log.info("Payment {} reached max retry attempts ({}). Leaving for reconciliation.", payment.getId(), maxAttempts);
        } else {
            int offsetMinutes = offsets.get(Math.min(nextRetryCount, offsets.size() - 1));
            payment.setNextActionAt(Instant.now().plus(offsetMinutes, ChronoUnit.MINUTES));
        }

        paymentRepository.save(payment);
    }

    private void recordStatusHistory(
            Payment payment,
            String fromStatus,
            String toStatus,
            String trigger,
            User changedBy
    ) {
        PaymentStatusHistory history = new PaymentStatusHistory();
        history.setPayment(payment);
        history.setFromStatus(fromStatus);
        history.setToStatus(toStatus);
        history.setTrigger(trigger);
        history.setChangedBy(changedBy);
        history.setChangedAt(Instant.now());

        paymentStatusHistoryRepository.save(history);
    }

    private void recordCompletedOutboxEvent(Payment payment) {
        Instant completedAt = Instant.now();
        PaymentCompletedEvent eventPayload = new PaymentCompletedEvent(
                payment.getId(),
                payment.getCustomer().getUserId().longValue(),
                payment.getService().getBiller().getCode(),
                payment.getBillAmount(),
                payment.getFeeAmount(),
                payment.getBillerReference(),
                completedAt
        );
        saveOutboxEvent(payment, "PAYMENT_COMPLETED", eventPayload, completedAt);
    }

    private void recordFailedOutboxEvent(Payment payment, String reason) {
        Instant failedAt = Instant.now();
        PaymentFailedEvent eventPayload = new PaymentFailedEvent(
                payment.getId(),
                payment.getCustomer().getUserId().longValue(),
                payment.getService().getBiller().getCode(),
                payment.getBillAmount(),
                reason,
                failedAt
        );
        saveOutboxEvent(payment, "PAYMENT_FAILED", eventPayload, failedAt);
    }

    private void saveOutboxEvent(Payment payment, String eventType, Object payloadObj, Instant createdAt) {
        OutboxEvent event = new OutboxEvent();
        event.setPayment(payment);
        event.setEventType(eventType);
        event.setStatus("PENDING");
        event.setPayload(serializePayload(payloadObj));
        event.setCreatedAt(createdAt);

        outboxEventRepository.save(event);
    }

    private String serializePayload(Object payloadObj) {
        try {
            return objectMapper.writeValueAsString(payloadObj);
        } catch (JacksonException ex) {
            throw new IllegalStateException("Failed to serialize outbox event payload", ex);
        }
    }
    private int getIntConfig(String key, int defaultValue) {
        return systemConfigRepository.findById(key)
                .map(cfg -> Integer.parseInt(cfg.getConfigValue().trim()))
                .orElse(defaultValue);
    }

    private List<Integer> getOffsetsConfig(String key, List<Integer> defaultValue) {
        return systemConfigRepository.findById(key)
                .map(cfg -> Arrays.stream(cfg.getConfigValue().split(","))
                        .map(String::trim)
                        .map(Integer::parseInt)
                        .toList())
                .orElse(defaultValue);
    }
}