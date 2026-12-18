package com.paylink.paylink_backend.payment.service;

import com.paylink.paylink_backend.common.entity.OutboxEvent;
import com.paylink.paylink_backend.common.entity.Payment;
import com.paylink.paylink_backend.common.entity.PaymentInputValue;
import com.paylink.paylink_backend.common.entity.PaymentStatusHistory;
import com.paylink.paylink_backend.common.entity.User;
import com.paylink.paylink_backend.common.event.PaymentCompletedEvent;
import com.paylink.paylink_backend.common.event.PaymentFailedEvent;
import com.paylink.paylink_backend.common.exception.ResourceNotFoundException;
import com.paylink.paylink_backend.payment.dtos.TopUpNetCallbackRequest;
import com.paylink.paylink_backend.payment.dtos.TopUpNetCallbackResponse;
import com.paylink.paylink_backend.payment.repository.OutboxEventRepository;
import com.paylink.paylink_backend.payment.repository.PaymentInputValueRepository;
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

import java.time.Instant;
import java.util.Locale;
import java.util.Set;

@Slf4j
@Service
@RequiredArgsConstructor
public class TopUpNetCallbackService {

    private static final String TOPUPNET_BILLER_CODE = "TOPUPNET";
    private static final String PHONE_NUMBER_FIELD_KEY = "phone_number";
    private static final long MAX_FUTURE_SKEW_SECONDS = 300;
    private static final Set<String> TERMINAL_STATES = Set.of("Completed", "Refunded", "Rejected");

    private final PaymentRepository paymentRepository;
    private final PaymentInputValueRepository paymentInputValueRepository;
    private final CallbackEventRecorder callbackEventRecorder;
    private final PaymentStatusHistoryRepository paymentStatusHistoryRepository;
    private final OutboxEventRepository outboxEventRepository;
    private final AgentCommissionCalculator agentCommissionCalculator;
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

        validateCallbackMatchesPayment(payment, paymentReference, request);

        String currentStatus = payment.getStatus();
        if (TERMINAL_STATES.contains(currentStatus)) {
            log.info("Ignoring TopUpNet callback for paymentReference={} already in terminal state={}",
                    paymentReference, currentStatus);
            return new TopUpNetCallbackResponse(
                    paymentReference,
                    currentStatus,
                    true,
                    "Payment already in terminal state; callback ignored"
            );
        }

        if (!"SentToBiller".equals(currentStatus) && !"Unknown".equals(currentStatus)) {
            throw new IllegalStateException(
                    "Payment " + paymentReference + " is in state " + currentStatus
                            + " and cannot be settled by callback");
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

        boolean inserted = callbackEventRecorder.recordIfAbsent(
                payment.getService().getBiller().getId(),
                eventKey,
                keySource
        );
        if (!inserted) {
            log.info("Ignoring duplicate TopUpNet callback for paymentReference={}, eventKey={}, currentStatus={}",
                    paymentReference, eventKey, payment.getStatus());
            return new TopUpNetCallbackResponse(
                    paymentReference,
                    payment.getStatus(),
                    true,
                    "Duplicate callback ignored"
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

    private void validateCallbackMatchesPayment(
            Payment payment,
            String paymentReference,
            TopUpNetCallbackRequest request
    ) {
        if (!payment.getPaymentReference().equals(paymentReference)) {
            throw new IllegalArgumentException("Callback payment reference does not match payment");
        }

        String billerCode = payment.getService().getBiller().getCode();
        if (!TOPUPNET_BILLER_CODE.equalsIgnoreCase(billerCode)) {
            throw new IllegalArgumentException(
                    "Payment " + paymentReference + " does not belong to TopUpNet");
        }

        if (request.amount() == null || request.amount().compareTo(payment.getBillAmount()) != 0) {
            throw new IllegalArgumentException("Callback amount does not match payment amount");
        }

        if (!payment.getWallet().getCurrency().equals(request.currency())) {
            throw new IllegalArgumentException("Callback currency does not match payment currency");
        }

        String storedPhoneNumber = paymentInputValueRepository
                .findByPayment_IdAndServiceInputField_FieldKey(payment.getId(), PHONE_NUMBER_FIELD_KEY)
                .map(PaymentInputValue::getValue)
                .orElseThrow(() -> new IllegalArgumentException(
                        "Stored TopUpNet phone number was not found for payment"));
        if (request.phoneNumber() == null
                || !storedPhoneNumber.trim().equals(request.phoneNumber().trim())) {
            throw new IllegalArgumentException("Callback phone number does not match payment");
        }

        Instant completedAt = request.completedAt();
        if (completedAt == null
                || completedAt.isBefore(payment.getCreatedAt())
                || completedAt.isAfter(Instant.now().plusSeconds(MAX_FUTURE_SKEW_SECONDS))) {
            throw new IllegalArgumentException(
                    "Callback completion time is outside the permitted range");
        }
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
            agentCommissionCalculator.applyCommission(payment);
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
