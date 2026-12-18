package com.paylink.paylink_backend.payment.service;

import com.paylink.paylink_backend.integration.BillerAdapter;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;
import com.paylink.paylink_backend.common.entity.*;
import com.paylink.paylink_backend.common.event.PaymentCompletedEvent;
import com.paylink.paylink_backend.common.event.PaymentFailedEvent;
import com.paylink.paylink_backend.common.exception.FraudCheckException;
import com.paylink.paylink_backend.common.exception.InsufficientFundsException;
import com.paylink.paylink_backend.common.exception.ResourceNotFoundException;
import com.paylink.paylink_backend.common.repository.*;
import com.paylink.paylink_backend.fee.FeeBreakdown;
import com.paylink.paylink_backend.fee.FeeService;
import com.paylink.paylink_backend.fraud.service.FraudService;
import com.paylink.paylink_backend.integration.BillerGateway;
import com.paylink.paylink_backend.payment.dtos.PaymentCreationResult;
import com.paylink.paylink_backend.payment.dtos.PaymentLookupResponse;
import com.paylink.paylink_backend.payment.dtos.PaymentRequest;
import com.paylink.paylink_backend.payment.dtos.PaymentResponse;
import com.paylink.paylink_backend.payment.dtos.PaymentStatusHistoryResponse;
import com.paylink.paylink_backend.payment.dtos.TopUpNetCallbackRequest;
import com.paylink.paylink_backend.payment.repository.OutboxEventRepository;
import com.paylink.paylink_backend.payment.repository.PaymentInputValueRepository;
import com.paylink.paylink_backend.payment.repository.PaymentRepository;
import com.paylink.paylink_backend.payment.repository.PaymentStatusHistoryRepository;
import com.paylink.paylink_backend.payment.state.PaymentStateFactory;
import com.paylink.paylink_backend.wallet.WalletService;
import lombok.AllArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Service
@AllArgsConstructor
public class PaymentService {

    private static final Logger log = LoggerFactory.getLogger(PaymentService.class);

    private final PaymentRepository paymentRepository;
    private final PaymentInputValueRepository paymentInputValueRepository;
    private final OutboxEventRepository outboxEventRepository;
    private final PaymentStatusHistoryRepository paymentStatusHistoryRepository;
    private final FraudService fraudService;
    private final WalletService walletService;
    private final UserRepository userRepository;
    private final WalletRepository walletRepository;
    private final BillerServiceRepository billerServiceRepository;
    private final PromotionRepository promotionRepository;
    private final BillerGateway billerGateway;
    private final FeeService feeService;
    private final ServiceInputFieldRepository serviceInputFieldRepository;
    private final ObjectMapper objectMapper;

    public PaymentResponse getPayment(String paymentReference, String email) {
        Payment payment = paymentRepository
                .findByPaymentReferenceAndCustomerEmail(paymentReference, email)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Payment not found with reference: " + paymentReference));
        return PaymentResponse.from(payment);
    }

    public PaymentLookupResponse getPaymentWithHistory(String paymentReference) {
        Payment payment = paymentRepository.findByPaymentReference(paymentReference)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Payment not found with reference: " + paymentReference));

        List<PaymentStatusHistoryResponse> history =
                paymentStatusHistoryRepository
                        .findByPaymentIdOrderByChangedAt(payment.getId())
                        .stream()
                        .map(PaymentStatusHistoryResponse::from)
                        .toList();

        return new PaymentLookupResponse(
                PaymentResponse.from(payment),
                history
        );
    }

    public List<PaymentResponse> getPaymentsByCustomerEmail(String email) {
        return paymentRepository.findByCustomerEmailOrderByCreatedAtDesc(email)
                .stream()
                .map(PaymentResponse::from)
                .toList();
    }

    @Transactional(noRollbackFor = {
            FraudCheckException.class,
            InsufficientFundsException.class
    })
    public PaymentResponse createPayment(String idempotencyKey, PaymentRequest request, String email) {
        return createPaymentWithStatus(idempotencyKey, request, email).response();
    }

    @Transactional(noRollbackFor = {
            FraudCheckException.class,
            InsufficientFundsException.class
    })
    public PaymentCreationResult createPaymentWithStatus(String idempotencyKey, PaymentRequest request, String email) {
        Optional<Payment> existingPayment =
                paymentRepository.findByIdempotencyKeyAndCustomerEmail(idempotencyKey, email);

        if (existingPayment.isPresent()) {
            return new PaymentCreationResult(PaymentResponse.from(existingPayment.get()), false);
        }

        User customer = userRepository.findByEmail(email)
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));

        Wallet wallet = walletRepository.findByUserId(customer.getUserId())
                .orElseThrow(() -> new ResourceNotFoundException("Wallet not found"));

        BillerService service = billerServiceRepository.findById(request.serviceId())
                .orElseThrow(() -> new ResourceNotFoundException("Service not found"));
        String customerReference = getRequiredCustomerReference(service, request.inputValues());

        User agent = null;
        if (request.agentId() != null) {
            agent = userRepository.findById(request.agentId())
                    .orElseThrow(() -> new ResourceNotFoundException("Agent not found"));
            if (agent.getRole() != Role.AGENT) {
                throw new IllegalArgumentException("User is not an agent");
            }
        }

        Instant now = Instant.now();

        Promotion promotion = promotionRepository
                .findFirstByBiller_IdAndIsEnabledTrueAndStartsAtLessThanEqualAndEndsAtGreaterThanEqual(
                        service.getBiller().getId(),
                        now,
                        now
                )
                .orElse(null);

        FeeBreakdown feeBreakdown = feeService.calculateFee(
                service.getFeeRule(),
                request.billAmount()
        );

        BigDecimal feeAmount = feeBreakdown.feeAmount();
        BigDecimal totalAmount = feeBreakdown.totalAmount();

        if (promotion != null) {
            feeAmount = BigDecimal.ZERO.setScale(2);
            totalAmount = request.billAmount().add(feeAmount);
        }

        Payment payment = new Payment();
        payment.setCustomer(customer);
        payment.setAgent(agent);
        payment.setWallet(wallet);
        payment.setService(service);
        payment.setPromotion(promotion);
        payment.setPaymentReference("PAY-" + UUID.randomUUID());
        payment.setIdempotencyKey(idempotencyKey);
        payment.setBillAmount(request.billAmount());
        payment.setFeeAmount(feeAmount);
        payment.setStatus("Initiated");
        payment.setRetryCount(0);
        payment.setCreatedAt(now);
        payment.setUpdatedAt(now);

        payment = paymentRepository.save(payment);
        recordStatusHistory(payment, null, "Initiated", "PAYMENT_CREATED", customer);

        savePaymentInputValues(payment, request.inputValues());

        try {
            fraudService.validatePayment(customer.getUserId(), request.billAmount());
            walletService.holdFunds(
                    customer.getUserId().longValue(),
                    totalAmount,
                    payment.getPaymentReference()
            );
        } catch (FraudCheckException ex) {
            PaymentStateFactory.from(payment.getStatus()).reject(payment);
            payment.setFailureCode("FRAUD_REJECTED");
            payment.setFailureMessage(ex.getMessage());
            payment.setUpdatedAt(Instant.now());
            paymentRepository.save(payment);

            recordStatusHistory(payment, "Initiated", "Rejected", "FRAUD_CHECK_FAILED", null);
            recordFailedOutboxEvent(payment, ex.getMessage());
            throw ex;
        } catch (InsufficientFundsException ex) {
            PaymentStateFactory.from(payment.getStatus()).reject(payment);
            payment.setFailureCode("INSUFFICIENT_FUNDS");
            payment.setFailureMessage(ex.getMessage());
            payment.setUpdatedAt(Instant.now());
            paymentRepository.save(payment);

            recordStatusHistory(payment, "Initiated", "Rejected", "INSUFFICIENT_FUNDS", null);
            recordFailedOutboxEvent(payment, ex.getMessage());
            throw ex;
        }

        PaymentStateFactory.from(payment.getStatus()).holdFunds(payment);
        payment.setUpdatedAt(Instant.now());
        paymentRepository.save(payment);
        recordStatusHistory(payment, "Initiated", "FundsHeld", "FUNDS_HELD_SUCCESS", null);

        PaymentStateFactory.from(payment.getStatus()).sendToBiller(payment);
        payment.setUpdatedAt(Instant.now());
        paymentRepository.save(payment);
        recordStatusHistory(payment, "FundsHeld", "SentToBiller", "SENT_TO_BILLER", null);

        BillerAdapter.BillerPayResponse response;
        try {
            response = billerGateway.pay(new BillerAdapter.BillerPayRequest(
                    payment.getId(),
                    payment.getPaymentReference(),
                    service.getBiller().getCode(),
                    customerReference,
                    payment.getBillAmount()
            ));
        } catch (Exception ex) {
            PaymentStateFactory.from(payment.getStatus()).markUnknown(payment);
            payment.setFailureCode("BILLER_TIMEOUT");
            payment.setFailureMessage(ex.getMessage());
            payment.setUpdatedAt(Instant.now());
            payment.setNextActionAt(Instant.now().plusSeconds(60));
            paymentRepository.save(payment);
            recordStatusHistory(payment, "SentToBiller", "Unknown", "BILLER_TIMEOUT", null);
            return new PaymentCreationResult(PaymentResponse.from(payment), true);
        }

        if (response != null && "SUCCESS".equals(response.status())) {
            PaymentStateFactory.from(payment.getStatus()).complete(payment);
            payment.setBillerReference(response.billerReference());
            payment.setUpdatedAt(Instant.now());
            paymentRepository.save(payment);
            recordStatusHistory(payment, "SentToBiller", "Completed", "BILLER_CONFIRMED", null);

            walletService.captureHold(payment.getPaymentReference());

            if (payment.getAgent() != null) {
                BigDecimal commissionRate = new BigDecimal("0.40");

                BigDecimal commissionAmount = payment.getFeeAmount()
                        .multiply(commissionRate)
                        .setScale(4, RoundingMode.HALF_UP);

                payment.setCommissionRate(commissionRate);
                payment.setCommissionAmount(commissionAmount);

                paymentRepository.save(payment);
            }
            recordCompletedOutboxEvent(payment);

        } else if (response != null && "FAILED".equals(response.status())) {
            PaymentStateFactory.from(payment.getStatus()).fail(payment);
            payment.setFailureCode("BILLER_REFUSED");
            payment.setUpdatedAt(Instant.now());
            paymentRepository.save(payment);
            recordStatusHistory(payment, "SentToBiller", "Failed", "BILLER_REFUSED", null);

            walletService.releaseHold(payment.getPaymentReference());

            PaymentStateFactory.from(payment.getStatus()).refund(payment);
            payment.setUpdatedAt(Instant.now());
            paymentRepository.save(payment);
            recordStatusHistory(payment, "Failed", "Refunded", "HOLD_RELEASED", null);
            recordFailedOutboxEvent(payment, "BILLER_REFUSED");

        } else {
            PaymentStateFactory.from(payment.getStatus()).markUnknown(payment);
            payment.setUpdatedAt(Instant.now());
            payment.setNextActionAt(Instant.now().plusSeconds(60));
            paymentRepository.save(payment);
            recordStatusHistory(payment, "SentToBiller", "Unknown", "BILLER_TIMEOUT", null);
        }

        return new PaymentCreationResult(PaymentResponse.from(payment), true);
    }

    @Transactional
    public void processTopUpNetCallback(TopUpNetCallbackRequest callback) {
        if (!"success".equals(callback.status()) && !"failed".equals(callback.status())) {
            throw new IllegalArgumentException("Callback status must be success or failed");
        }

        Payment payment = paymentRepository
                .findByPaymentReferenceForUpdate(callback.paymentRef())
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Payment not found for reference: " + callback.paymentRef()));
        if (!payment.getPaymentReference().equals(callback.paymentRef())) {
            throw new IllegalArgumentException("Callback payment reference does not match payment");
        }
        if (!"TOPUPNET".equalsIgnoreCase(payment.getService().getBiller().getCode())) {
            throw new IllegalArgumentException("Callback payment is not for TopUpNet");
        }
        if (callback.amount().compareTo(payment.getBillAmount()) != 0) {
            throw new IllegalArgumentException("Callback amount does not match payment amount");
        }
        if (!payment.getWallet().getCurrency().equals(callback.currency())) {
            throw new IllegalArgumentException("Callback currency does not match payment currency");
        }

        String storedPhoneNumber = paymentInputValueRepository
                .findByPayment_IdAndServiceInputField_FieldKey(payment.getId(), "phone_number")
                .map(PaymentInputValue::getValue)
                .orElseThrow(() -> new IllegalArgumentException(
                        "Stored TopUpNet phone number was not found for payment"));
        if (!storedPhoneNumber.equals(callback.phoneNumber())) {
            throw new IllegalArgumentException("Callback phone number does not match payment");
        }

        Instant completedAt = callback.completedAt();
        if (completedAt == null
                || completedAt.isBefore(payment.getCreatedAt())
                || completedAt.isAfter(Instant.now().plusSeconds(300))) {
            throw new IllegalArgumentException(
                    "Callback completion time is outside the permitted range");
        }

        String currentStatus = payment.getStatus();
        if (!"SentToBiller".equals(currentStatus) && !"Unknown".equals(currentStatus)) {
            log.info("Ignoring duplicate TopUpNet callback for paymentRef={} status={}",
                    callback.paymentRef(), currentStatus);
            return;
        }

        payment.setBillerReference(callback.paymentRef());
        payment.setUpdatedAt(Instant.now());
        if ("success".equals(callback.status())) {
            PaymentStateFactory.from(currentStatus).complete(payment);
            payment.setNextActionAt(null);
            paymentRepository.save(payment);
            recordStatusHistory(payment, currentStatus, "Completed", "TOPUPNET_CALLBACK_SUCCESS", null);
            walletService.captureHold(payment.getPaymentReference());

            if (payment.getAgent() != null) {
                BigDecimal commissionRate = new BigDecimal("0.40");
                BigDecimal commissionAmount = payment.getFeeAmount()
                        .multiply(commissionRate)
                        .setScale(4, RoundingMode.HALF_UP);
                payment.setCommissionRate(commissionRate);
                payment.setCommissionAmount(commissionAmount);
                paymentRepository.save(payment);
            }
            recordCompletedOutboxEvent(payment);
            return;
        }

        PaymentStateFactory.from(currentStatus).fail(payment);
        payment.setFailureCode("BILLER_REFUSED");
        payment.setFailureMessage(callback.failureReason());
        payment.setNextActionAt(null);
        paymentRepository.save(payment);
        recordStatusHistory(payment, currentStatus, "Failed", "TOPUPNET_CALLBACK_FAILED", null);
        walletService.releaseHold(payment.getPaymentReference());

        PaymentStateFactory.from(payment.getStatus()).refund(payment);
        payment.setUpdatedAt(Instant.now());
        paymentRepository.save(payment);
        recordStatusHistory(payment, "Failed", "Refunded", "HOLD_RELEASED", null);
        recordFailedOutboxEvent(payment, "BILLER_REFUSED");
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

    private void savePaymentInputValues(Payment payment, Map<Integer, String> inputValues) {
        if (inputValues == null || inputValues.isEmpty()) {
            return;
        }

        Instant now = Instant.now();
        for (Map.Entry<Integer, String> entry : inputValues.entrySet()) {
            Integer fieldId = entry.getKey();
            String value = entry.getValue();

            ServiceInputField field = serviceInputFieldRepository.findById(fieldId)
                    .orElseThrow(() -> new ResourceNotFoundException("Service input field not found: " + fieldId));

            PaymentInputValueId id = new PaymentInputValueId();
            id.setPaymentId(payment.getId());
            id.setFieldId(fieldId);

            PaymentInputValue inputValue = new PaymentInputValue();
            inputValue.setId(id);
            inputValue.setPayment(payment);
            inputValue.setServiceInputField(field);
            inputValue.setService(payment.getService());
            inputValue.setValue(value);
            inputValue.setCreatedAt(now);

            paymentInputValueRepository.save(inputValue);
        }
    }

    private String getRequiredCustomerReference(
            BillerService service,
            Map<Integer, String> inputValues
    ) {
        String expectedFieldKey = switch (service.getBiller().getCode().toUpperCase(Locale.ROOT)) {
            case "ELECTROCO" -> "meter_number";
            case "AQUACO" -> "billId";
            case "TOPUPNET" -> "phone_number";
            default -> throw new IllegalArgumentException(
                    "No customer reference field is configured for biller "
                            + service.getBiller().getCode());
        };
        ServiceInputField requiredField = service.getInputFields().stream()
                .filter(field -> Boolean.TRUE.equals(field.getIsRequired())
                        && Boolean.TRUE.equals(field.getIsActive())
                        && expectedFieldKey.equals(field.getFieldKey()))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException(
                        "No active required " + expectedFieldKey
                                + " field is configured for this service"));
        String customerReference = inputValues == null
                ? null
                : inputValues.get(requiredField.getId());
        if (customerReference == null || customerReference.isBlank()) {
            throw new IllegalArgumentException(
                    requiredField.getLabel() + " is required");
        }
        return customerReference.trim();
    }
}