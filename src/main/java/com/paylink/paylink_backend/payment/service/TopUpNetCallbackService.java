package com.paylink.paylink_backend.payment.service;

import com.paylink.paylink_backend.common.entity.OutboxEvent;
import com.paylink.paylink_backend.common.entity.Payment;
import com.paylink.paylink_backend.common.entity.PaymentStatusHistory;
import com.paylink.paylink_backend.common.entity.User;
import com.paylink.paylink_backend.common.event.PaymentCompletedEvent;
import com.paylink.paylink_backend.common.event.PaymentFailedEvent;
import com.paylink.paylink_backend.common.exception.ResourceNotFoundException;
import com.paylink.paylink_backend.fraud.repository.SystemConfigRepository;
import com.paylink.paylink_backend.payment.dtos.TopUpNetCallbackRequest;
import com.paylink.paylink_backend.payment.dtos.TopUpNetCallbackResponse;
import com.paylink.paylink_backend.payment.repository.CallbackEventRepository;
import com.paylink.paylink_backend.payment.repository.OutboxEventRepository;
import com.paylink.paylink_backend.payment.repository.PaymentRepository;
import com.paylink.paylink_backend.payment.repository.PaymentStatusHistoryRepository;
import com.paylink.paylink_backend.payment.state.PaymentStateFactory;
import com.paylink.paylink_backend.wallet.WalletService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.Locale;
import java.util.Set;

@Slf4j
@Service
@RequiredArgsConstructor
public class TopUpNetCallbackService {

    private static final String TOPUPNET_BILLER_CODE = "TOPUPNET";
    private static final String COMMISSION_RATE_CONFIG_KEY = "commission.agent_rate";
    private static final BigDecimal DEFAULT_AGENT_COMMISSION_RATE = new BigDecimal("0.40");
    private static final Set<String> TERMINAL_STATES = Set.of("Completed", "Refunded", "Rejected");

    private final PaymentRepository paymentRepository;
    private final CallbackEventRepository callbackEventRepository;
    private final PaymentStatusHistoryRepository paymentStatusHistoryRepository;
    private final OutboxEventRepository outboxEventRepository;
    private final SystemConfigRepository systemConfigRepository;
    private final WalletService walletService;
    private final ObjectMapper objectMapper;

    @Transactional
    public TopUpNetCallbackResponse handleCallback(TopUpNetCallbackRequest request) {
        String paymentReference = request.paymentRef().trim();
        String normalizedStatus = normalizeStatus(request.status());

        log.info("Received TopUpNet callback for paymentReference={}, status={}",
                paymentReference, normalizedStatus);

        Payment payment = paymentRepository.findByPaymentReferenceForUpdate(paymentReference)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Payment not found with reference: " + paymentReference));

        String billerCode = payment.getService().getBiller().getCode();
        if (!TOPUPNET_BILLER_CODE.equalsIgnoreCase(billerCode)) {
            throw new IllegalArgumentException(
                    "Payment " + paymentReference + " does not belong to TopUpNet");
        }

        String eventKey;
        String keySource;
        if (request.eventId() != null && !request.eventId().isBlank()) {
            eventKey = request.eventId().trim();
            keySource = "BILLER_EVENT_ID";
        } else {
            eventKey = paymentReference + ":" + normalizedStatus;
            keySource = "DERIVED";
        }

        int inserted = callbackEventRepository.insertIfAbsent(
                payment.getService().getBiller().getId(),
                eventKey,
                keySource
        );
        if (inserted == 0) {
            log.info("Ignoring duplicate TopUpNet callback for paymentReference={}, eventKey={}, currentStatus={}",
                    paymentReference, eventKey, payment.getStatus());
            return new TopUpNetCallbackResponse(
                    paymentReference,
                    payment.getStatus(),
                    true,
                    "Duplicate callback ignored"
            );
        }

        if (TERMINAL_STATES.contains(payment.getStatus())) {
            log.info("Ignoring TopUpNet callback for paymentReference={} already in terminal state={}",
                    paymentReference, payment.getStatus());
            return new TopUpNetCallbackResponse(
                    paymentReference,
                    payment.getStatus(),
                    true,
                    "Payment already in terminal state; callback ignored"
            );
        }

        if ("SUCCESS".equals(normalizedStatus)) {
            completePayment(payment, request);
        } else {
            failAndRefundPayment(payment, request);
        }

        return new TopUpNetCallbackResponse(
                paymentReference,
                payment.getStatus(),
                false,
                "Callback processed"
        );
    }

    private void completePayment(Payment payment, TopUpNetCallbackRequest request) {
        String previousStatus = payment.getStatus();
        Instant now = Instant.now();

        PaymentStateFactory.from(previousStatus).complete(payment);
        if (request.billerReference() != null && !request.billerReference().isBlank()) {
            payment.setBillerReference(request.billerReference().trim());
        }
        payment.setNextActionAt(null);
        payment.setUpdatedAt(now);
        paymentRepository.save(payment);
        recordStatusHistory(payment, previousStatus, "Completed", "BILLER_CONFIRMED", null);

        walletService.captureHold(payment.getPaymentReference());

        if (payment.getAgent() != null) {
            BigDecimal commissionRate = resolveAgentCommissionRate();
            BigDecimal commissionAmount = payment.getFeeAmount()
                    .multiply(commissionRate)
                    .setScale(4, RoundingMode.HALF_UP);
            payment.setCommissionRate(commissionRate);
            payment.setCommissionAmount(commissionAmount);
            paymentRepository.save(payment);
        }

        recordCompletedOutboxEvent(payment);
        log.info("Transitioned paymentReference={} from {} to Completed via TopUpNet callback",
                payment.getPaymentReference(), previousStatus);
    }

    private void failAndRefundPayment(Payment payment, TopUpNetCallbackRequest request) {
        String previousStatus = payment.getStatus();
        Instant now = Instant.now();
        String failureReason = (request.failureReason() != null && !request.failureReason().isBlank())
                ? request.failureReason().trim()
                : "BILLER_REFUSED";

        PaymentStateFactory.from(previousStatus).fail(payment);
        payment.setFailureCode("BILLER_REFUSED");
        payment.setFailureMessage(failureReason);
        payment.setNextActionAt(null);
        payment.setUpdatedAt(now);
        paymentRepository.save(payment);
        recordStatusHistory(payment, previousStatus, "Failed", "BILLER_REFUSED", null);

        walletService.releaseHold(payment.getPaymentReference());

        PaymentStateFactory.from(payment.getStatus()).refund(payment);
        payment.setUpdatedAt(Instant.now());
        paymentRepository.save(payment);
        recordStatusHistory(payment, "Failed", "Refunded", "HOLD_RELEASED", null);

        recordFailedOutboxEvent(payment, failureReason);
        log.info("Transitioned paymentReference={} from {} to Failed -> Refunded via TopUpNet callback",
                payment.getPaymentReference(), previousStatus);
    }

    private String normalizeStatus(String rawStatus) {
        String normalized = rawStatus.trim().toUpperCase(Locale.ROOT);
        if (!"SUCCESS".equals(normalized) && !"FAILED".equals(normalized)) {
            throw new IllegalArgumentException(
                    "Invalid callback status '" + rawStatus + "'; expected SUCCESS or FAILED");
        }
        return normalized;
    }

    private BigDecimal resolveAgentCommissionRate() {
        return systemConfigRepository.findById(COMMISSION_RATE_CONFIG_KEY)
                .map(cfg -> {
                    try {
                        BigDecimal val = new BigDecimal(cfg.getConfigValue().trim());
                        return (val.compareTo(BigDecimal.ZERO) > 0 && val.compareTo(BigDecimal.ONE) <= 0)
                                ? val
                                : DEFAULT_AGENT_COMMISSION_RATE;
                    } catch (Exception ex) {
                        log.warn("Invalid {} config '{}', using default {}",
                                COMMISSION_RATE_CONFIG_KEY, cfg.getConfigValue(), DEFAULT_AGENT_COMMISSION_RATE);
                        return DEFAULT_AGENT_COMMISSION_RATE;
                    }
                })
                .orElse(DEFAULT_AGENT_COMMISSION_RATE);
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
                payment.getAgent() != null ? payment.getAgent().getUserId().longValue() : null,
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
}