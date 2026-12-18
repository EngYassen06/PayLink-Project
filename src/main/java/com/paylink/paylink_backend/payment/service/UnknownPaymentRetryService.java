package com.paylink.paylink_backend.payment.service;

import com.paylink.paylink_backend.common.entity.OutboxEvent;
import com.paylink.paylink_backend.common.entity.Payment;
import com.paylink.paylink_backend.common.entity.PaymentInputValue;
import com.paylink.paylink_backend.common.entity.PaymentStatusHistory;
import com.paylink.paylink_backend.common.entity.User;
import com.paylink.paylink_backend.common.event.PaymentCompletedEvent;
import com.paylink.paylink_backend.common.event.PaymentFailedEvent;
import com.paylink.paylink_backend.common.exception.ResourceNotFoundException;
import com.paylink.paylink_backend.common.repository.SystemConfigRepository;
import com.paylink.paylink_backend.integration.BillerAdapter;
import com.paylink.paylink_backend.integration.BillerGateway;
import com.paylink.paylink_backend.payment.repository.BillerQueryInfo;
import com.paylink.paylink_backend.payment.repository.OutboxEventRepository;
import com.paylink.paylink_backend.payment.repository.PaymentInputValueRepository;
import com.paylink.paylink_backend.payment.repository.PaymentRepository;
import com.paylink.paylink_backend.payment.repository.PaymentStatusHistoryRepository;
import com.paylink.paylink_backend.payment.state.PaymentStateFactory;
import com.paylink.paylink_backend.wallet.WalletService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

@Slf4j
@Service
@RequiredArgsConstructor
public class UnknownPaymentRetryService {

    private static final int DEFAULT_MAX_ATTEMPTS = 3;
    private static final List<Integer> DEFAULT_OFFSETS_MINUTES = List.of(1, 5, 15);

    private final BillerGateway billerGateway;
    private final PaymentRepository paymentRepository;
    private final PaymentInputValueRepository paymentInputValueRepository;
    private final PaymentStatusHistoryRepository paymentStatusHistoryRepository;
    private final OutboxEventRepository outboxEventRepository;
    private final SystemConfigRepository systemConfigRepository;
    private final AgentCommissionCalculator agentCommissionCalculator;
    private final WalletService walletService;
    private final ObjectMapper objectMapper;

    public BillerAdapter.BillerPayResponse queryBiller(Long id) {
        BillerQueryInfo info = paymentRepository.findQueryInfo(id).orElse(null);
        if (info == null) {
            return null;
        }

        try {
            return billerGateway.queryStatus(info.billerCode(), info.paymentReference());
        } catch (Exception ex) {
            log.warn("Retry queryStatus failed/timed out for payment {}: {}", id, ex.getMessage());
            return null;
        }
    }

    @Transactional
    public void applyResult(Long id, BillerAdapter.BillerPayResponse response) {
        Payment payment = paymentRepository.findByIdForUpdate(id)
                .orElseThrow(() -> new ResourceNotFoundException("Payment not found: " + id));

        String fromStatus = payment.getStatus();
        if (!"Unknown".equals(fromStatus) && !"SentToBiller".equals(fromStatus)) {
            return;
        }

        if (response != null
                && ("SUCCESS".equals(response.status()) || "FAILED".equals(response.status()))
                && !matchesStoredPayment(payment, response)) {
            handleStillUnknown(payment);
            return;
        }

        if (response != null && "SUCCESS".equals(response.status())) {
            completePayment(payment, fromStatus, response.billerReference(), "BILLER_CONFIRMED");
        } else if (response != null && "FAILED".equals(response.status())) {
            String failureReason = (response.message() != null && !response.message().isBlank())
                    ? response.message()
                    : "BILLER_REFUSED";
            failAndRefundPayment(payment, fromStatus, "BILLER_REFUSED", failureReason, "BILLER_REFUSED");
        } else {
            handleStillUnknown(payment);
        }
    }

    @Transactional
    public boolean resolveFromSettlement(Long id, boolean confirmed, String failureCode, String trigger) {
        Payment payment = paymentRepository.findByIdForUpdate(id)
                .orElseThrow(() -> new ResourceNotFoundException("Payment not found: " + id));

        if (!"Unknown".equals(payment.getStatus())) {
            return false;
        }

        if (confirmed) {
            completePayment(payment, "Unknown", payment.getBillerReference(), trigger);
        } else {
            failAndRefundPayment(payment, "Unknown", failureCode, failureCode, trigger);
        }
        return true;
    }

    private boolean matchesStoredPayment(
            Payment payment,
            BillerAdapter.BillerPayResponse response
    ) {
        String fieldKey = switch (payment.getService().getBiller().getCode().toUpperCase(Locale.ROOT)) {
            case "ELECTROCO" -> "meter_number";
            case "AQUACO" -> "billId";
            case "TOPUPNET" -> "phone_number";
            default -> null;
        };
        PaymentInputValue inputValue = fieldKey == null
                ? null
                : paymentInputValueRepository.findByPayment_IdAndServiceInputField_FieldKey(
                        payment.getId(), fieldKey
                ).orElse(null);
        return inputValue != null
                && response.billerReference() != null
                && response.billerReference().equals(payment.getPaymentReference())
                && response.amount() != null
                && response.amount().compareTo(payment.getBillAmount()) == 0
                && response.currency() != null
                && payment.getWallet() != null
                && response.currency().equals(payment.getWallet().getCurrency())
                && response.customerReference() != null
                && response.customerReference().equals(inputValue.getValue());
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void recordFailedAttempt(Long id) {
        Payment payment = paymentRepository.findByIdForUpdate(id).orElse(null);
        if (payment == null
                || (!"Unknown".equals(payment.getStatus())
                && !"SentToBiller".equals(payment.getStatus()))) {
            return;
        }
        handleStillUnknown(payment);
    }

    private void completePayment(
            Payment payment,
            String fromStatus,
            String billerReference,
            String trigger
    ) {
        PaymentStateFactory.from(payment.getStatus()).complete(payment);
        if (billerReference != null) {
            payment.setBillerReference(billerReference);
        }
        payment.setNextActionAt(null);
        payment.setUpdatedAt(Instant.now());
        paymentRepository.save(payment);
        recordStatusHistory(payment, fromStatus, "Completed", trigger, null);

        walletService.captureHold(payment.getPaymentReference());
        if (payment.getAgent() != null) {
            agentCommissionCalculator.applyCommission(payment);
            paymentRepository.save(payment);
        }
        recordCompletedOutboxEvent(payment);
    }

    private void failAndRefundPayment(
            Payment payment,
            String fromStatus,
            String failureCode,
            String failureMessage,
            String trigger
    ) {
        PaymentStateFactory.from(payment.getStatus()).fail(payment);
        payment.setFailureCode(failureCode);
        payment.setFailureMessage(failureMessage);
        payment.setNextActionAt(null);
        payment.setUpdatedAt(Instant.now());
        paymentRepository.save(payment);
        recordStatusHistory(payment, fromStatus, "Failed", trigger, null);

        walletService.releaseHold(payment.getPaymentReference());

        PaymentStateFactory.from(payment.getStatus()).refund(payment);
        payment.setUpdatedAt(Instant.now());
        paymentRepository.save(payment);
        recordStatusHistory(payment, "Failed", "Refunded", "HOLD_RELEASED", null);
        recordFailedOutboxEvent(payment, failureCode);
    }

    private void handleStillUnknown(Payment payment) {
        if ("SentToBiller".equals(payment.getStatus())) {
            // Dispatch never produced verifiable evidence: the provider knows nothing about this
            // reference, or the dispatch crashed before or during the call. Record the honest
            // status so the normal retry ladder and reconciliation see it as Unknown.
            PaymentStateFactory.from(payment.getStatus()).markUnknown(payment);
            recordStatusHistory(payment, "SentToBiller", "Unknown",
                    "DISPATCH_RECOVERY_UNVERIFIED", null);
        }

        int maxAttempts = getIntConfig("retry.unknown.max_attempts", DEFAULT_MAX_ATTEMPTS);
        List<Integer> offsets = getOffsetsConfig("retry.unknown.offsets_minutes", DEFAULT_OFFSETS_MINUTES);

        int nextRetryCount = payment.getRetryCount() + 1;
        payment.setRetryCount(nextRetryCount);
        payment.setUpdatedAt(Instant.now());

        if (nextRetryCount >= maxAttempts) {
            payment.setNextActionAt(null);
            log.info(
                    "Payment {} reached max retry attempts ({}). Leaving for reconciliation.",
                    payment.getId(),
                    maxAttempts
            );
        } else {
            int deltaMinutes = calculateDeltaMinutes(offsets, nextRetryCount);
            payment.setNextActionAt(Instant.now().plus(deltaMinutes, ChronoUnit.MINUTES));
        }

        paymentRepository.save(payment);
    }

    private int calculateDeltaMinutes(List<Integer> cumulativeOffsets, int nextRetryCount) {
        int index = Math.min(nextRetryCount, cumulativeOffsets.size() - 1);
        if (index == 0) {
            return Math.max(1, cumulativeOffsets.get(0));
        }
        int delta = cumulativeOffsets.get(index) - cumulativeOffsets.get(index - 1);
        return Math.max(1, delta);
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
                completedAt,
                payment.getAgent() != null
                        ? payment.getAgent().getUserId().longValue()
                        : null,
                payment.getCommissionAmount()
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
                .map(cfg -> {
                    try {
                        int val = Integer.parseInt(cfg.getConfigValue().trim());
                        return val > 0 ? val : defaultValue;
                    } catch (Exception ex) {
                        log.warn("Invalid int config for key '{}': '{}'. Falling back to default {}.",
                                key, cfg.getConfigValue(), defaultValue);
                        return defaultValue;
                    }
                })
                .orElse(defaultValue);
    }

    private List<Integer> getOffsetsConfig(String key, List<Integer> defaultValue) {
        return systemConfigRepository.findById(key)
                .map(cfg -> {
                    try {
                        List<Integer> parsed = Arrays.stream(cfg.getConfigValue().split(","))
                                .map(String::trim)
                                .map(Integer::parseInt)
                                .toList();
                        return parsed.isEmpty() ? defaultValue : parsed;
                    } catch (Exception ex) {
                        log.warn("Invalid offsets config for key '{}': '{}'. Falling back to default {}.",
                                key, cfg.getConfigValue(), defaultValue);
                        return defaultValue;
                    }
                })
                .orElse(defaultValue);
    }
}