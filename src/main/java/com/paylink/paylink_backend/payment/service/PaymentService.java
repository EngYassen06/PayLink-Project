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
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

@Service
@RequiredArgsConstructor
public class PaymentService {

    private static final Logger log = LoggerFactory.getLogger(PaymentService.class);

    /**
     * How long a payment may stay in SentToBiller before the retry worker reconciles it with the
     * provider. Longer than any adapter read timeout, so a slow dispatch is not raced, and short
     * enough that a crash between the hold commit and the provider call is picked up quickly.
     */
    private static final long DISPATCH_RECOVERY_DELAY_SECONDS = 60;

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
    private TransactionTemplate transactionTemplate;

    @Autowired
    public void setTransactionManager(PlatformTransactionManager transactionManager) {
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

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

    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public PaymentResponse createPayment(String idempotencyKey, PaymentRequest request, String email) {
        return createPaymentWithStatus(idempotencyKey, request, email).response();
    }

    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public PaymentCreationResult createPaymentWithStatus(String idempotencyKey, PaymentRequest request, String email) {
        BigDecimal billAmount = canonicalizeBillAmount(request.billAmount());
        Map<Integer, String> canonicalInputValues = canonicalizeInputValues(request.inputValues());
        PaymentRequest canonicalRequest = new PaymentRequest(
                request.serviceId(),
                billAmount,
                request.promotionId(),
                canonicalInputValues,
                request.agentId()
        );
        PreparedPayment prepared = inTransaction(
                () -> preparePayment(idempotencyKey, canonicalRequest, email)
        );
        if (prepared.rejection() != null) {
            throw prepared.rejection();
        }
        if (prepared.existingResponse() != null) {
            return new PaymentCreationResult(prepared.existingResponse(), false);
        }

        BillerAdapter.BillerPayResponse response;
        try {
            response = billerGateway.pay(prepared.billerRequest());
        } catch (IllegalStateException ex) {
            throw ex;
        } catch (Exception ex) {
            response = new BillerAdapter.BillerPayResponse(
                    "UNKNOWN", prepared.paymentReference(), ex.getMessage()
            );
        }

        BillerAdapter.BillerPayResponse billerResponse = response;
        PaymentResponse finalized = inTransaction(
                () -> finalizePayment(prepared.paymentReference(), billerResponse)
        );
        return new PaymentCreationResult(finalized, true);
    }

    private PreparedPayment preparePayment(
            String idempotencyKey,
            PaymentRequest request,
            String email
    ) {
        Optional<Payment> existingPayment =
                paymentRepository.findByIdempotencyKeyAndCustomerEmail(idempotencyKey, email);

        if (existingPayment.isPresent()) {
            return new PreparedPayment(
                    PaymentResponse.from(existingPayment.get()), null, null, null
            );
        }

        User customer = userRepository.findByEmail(email)
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));

        Wallet wallet = walletRepository.findByUserId(customer.getUserId())
                .orElseThrow(() -> new ResourceNotFoundException("Wallet not found"));

        BillerService service = billerServiceRepository.findById(request.serviceId())
                .orElseThrow(() -> new ResourceNotFoundException("Service not found"));
        String customerReference = getRequiredCustomerReference(service, request.inputValues());
        billerGateway.validateConfiguration(service.getBiller().getCode());

        User agent = null;
        if (request.agentId() != null) {
            agent = userRepository.findById(request.agentId())
                    .orElseThrow(() -> new ResourceNotFoundException("Agent not found"));
            if (agent.getRole() != Role.AGENT) {
                throw new IllegalArgumentException("User is not an agent");
            }
        }

        Instant now = Instant.now();
        BigDecimal billAmount = request.billAmount();

        Promotion promotion = promotionRepository
                .findFirstByBiller_IdAndIsEnabledTrueAndStartsAtLessThanEqualAndEndsAtGreaterThanEqual(
                        service.getBiller().getId(),
                        now,
                        now
                )
                .orElse(null);

        FeeBreakdown feeBreakdown = feeService.calculateFee(
                service.getFeeRule(),
                billAmount
        );

        BigDecimal feeAmount = feeBreakdown.feeAmount();
        BigDecimal totalAmount = feeBreakdown.totalAmount();

        if (promotion != null) {
            feeAmount = BigDecimal.ZERO.setScale(2);
            totalAmount = billAmount.add(feeAmount);
        }

        Payment payment = new Payment();
        payment.setCustomer(customer);
        payment.setAgent(agent);
        payment.setWallet(wallet);
        payment.setService(service);
        payment.setPromotion(promotion);
        payment.setPaymentReference("PAY-" + UUID.randomUUID());
        payment.setIdempotencyKey(idempotencyKey);
        payment.setBillAmount(billAmount);
        payment.setFeeAmount(feeAmount);
        payment.setStatus("Initiated");
        payment.setRetryCount(0);
        payment.setCreatedAt(now);
        payment.setUpdatedAt(now);

        payment = paymentRepository.save(payment);
        recordStatusHistory(payment, null, "Initiated", "PAYMENT_CREATED", customer);

        savePaymentInputValues(payment, request.inputValues());

        try {
            fraudService.validatePayment(customer.getUserId(), billAmount);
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
            return new PreparedPayment(PaymentResponse.from(payment), ex, null, null);
        } catch (InsufficientFundsException ex) {
            PaymentStateFactory.from(payment.getStatus()).reject(payment);
            payment.setFailureCode("INSUFFICIENT_FUNDS");
            payment.setFailureMessage(ex.getMessage());
            payment.setUpdatedAt(Instant.now());
            paymentRepository.save(payment);

            recordStatusHistory(payment, "Initiated", "Rejected", "INSUFFICIENT_FUNDS", null);
            recordFailedOutboxEvent(payment, ex.getMessage());
            return new PreparedPayment(PaymentResponse.from(payment), ex, null, null);
        }

        PaymentStateFactory.from(payment.getStatus()).holdFunds(payment);
        payment.setUpdatedAt(Instant.now());
        paymentRepository.save(payment);
        recordStatusHistory(payment, "Initiated", "FundsHeld", "FUNDS_HELD_SUCCESS", null);

        PaymentStateFactory.from(payment.getStatus()).sendToBiller(payment);
        payment.setUpdatedAt(Instant.now());
        payment.setNextActionAt(Instant.now().plusSeconds(DISPATCH_RECOVERY_DELAY_SECONDS));
        paymentRepository.save(payment);
        recordStatusHistory(payment, "FundsHeld", "SentToBiller", "SENT_TO_BILLER", null);

        return new PreparedPayment(
                null,
                null,
                payment.getPaymentReference(),
                new BillerAdapter.BillerPayRequest(
                        payment.getId(),
                        payment.getPaymentReference(),
                        service.getBiller().getCode(),
                        customerReference,
                        payment.getBillAmount(),
                        wallet.getCurrency()
                )
        );
    }

    private PaymentResponse finalizePayment(
            String paymentReference,
            BillerAdapter.BillerPayResponse response
    ) {
        Payment payment = paymentRepository.findByPaymentReferenceForUpdate(paymentReference)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Payment not found for reference: " + paymentReference));

        String currentStatus = payment.getStatus();
        if (!"SentToBiller".equals(currentStatus) && !"Unknown".equals(currentStatus)) {
            // A callback or a reconciliation pass already settled this payment while the dispatch
            // was still in flight. The settled payment is the answer; transitioning again here
            // would fail after the money had already moved.
            log.info("Skipping finalisation for paymentRef={} because it is already {}",
                    paymentReference, currentStatus);
            return PaymentResponse.from(payment);
        }

        if (response != null
                && ("SUCCESS".equals(response.status()) || "FAILED".equals(response.status()))
                && !matchesStoredPayment(payment, response)) {
            response = new BillerAdapter.BillerPayResponse(
                    "UNKNOWN",
                    response.billerReference(),
                    "Terminal biller response did not match the stored payment",
                    response.customerReference(),
                    response.amount(),
                    response.currency()
            );
        }
        if (response != null && "SUCCESS".equals(response.status())) {
            PaymentStateFactory.from(payment.getStatus()).complete(payment);
            payment.setBillerReference(response.billerReference());
            payment.setNextActionAt(null);
            payment.setUpdatedAt(Instant.now());
            paymentRepository.save(payment);
            recordStatusHistory(payment, currentStatus, "Completed", "BILLER_CONFIRMED", null);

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
            payment.setNextActionAt(null);
            payment.setUpdatedAt(Instant.now());
            paymentRepository.save(payment);
            recordStatusHistory(payment, currentStatus, "Failed", "BILLER_REFUSED", null);

            walletService.releaseHold(payment.getPaymentReference());

            PaymentStateFactory.from(payment.getStatus()).refund(payment);
            payment.setUpdatedAt(Instant.now());
            paymentRepository.save(payment);
            recordStatusHistory(payment, "Failed", "Refunded", "HOLD_RELEASED", null);
            recordFailedOutboxEvent(payment, "BILLER_REFUSED");

        } else {
            PaymentStateFactory.from(payment.getStatus()).markUnknown(payment);
            payment.setFailureCode("BILLER_UNCONFIRMED");
            payment.setFailureMessage(response == null
                    ? "No biller response"
                    : "Biller response was not verifiable: " + response.message());
            payment.setUpdatedAt(Instant.now());
            payment.setNextActionAt(Instant.now().plusSeconds(60));
            paymentRepository.save(payment);
            recordStatusHistory(payment, currentStatus, "Unknown", "BILLER_TIMEOUT", null);
        }

        return PaymentResponse.from(payment);
    }

    private boolean matchesStoredPayment(
            Payment payment,
            BillerAdapter.BillerPayResponse response
    ) {
        String billerCode = payment.getService().getBiller().getCode();
        String fieldKey = switch (billerCode.toUpperCase(Locale.ROOT)) {
            case "ELECTROCO" -> "meter_number";
            case "AQUACO" -> "billId";
            case "TOPUPNET" -> "phone_number";
            default -> null;
        };
        Optional<String> expectedCustomerReference = fieldKey == null
                ? Optional.empty()
                : paymentInputValueRepository.findByPayment_IdAndServiceInputField_FieldKey(
                        payment.getId(), fieldKey
                ).map(PaymentInputValue::getValue);
        return response.billerReference() != null
                && response.billerReference().equals(payment.getPaymentReference())
                && response.amount() != null
                && response.amount().compareTo(payment.getBillAmount()) == 0
                && response.currency() != null
                && response.currency().equals(payment.getWallet().getCurrency())
                && response.customerReference() != null
                && expectedCustomerReference.isPresent()
                && response.customerReference().equals(expectedCustomerReference.get());
    }

    private <T> T inTransaction(Supplier<T> operation) {
        return transactionTemplate == null
                ? operation.get()
                : transactionTemplate.execute(status -> operation.get());
    }

    private BigDecimal canonicalizeBillAmount(BigDecimal amount) {
        if (amount == null
                || amount.signum() <= 0
                || amount.scale() > 2
                || amount.setScale(2, RoundingMode.UNNECESSARY).precision() > 18) {
            throw new IllegalArgumentException(
                    "Bill amount must be positive and fit DECIMAL(18,2) without rounding");
        }
        return amount.setScale(2, RoundingMode.UNNECESSARY);
    }

    private Map<Integer, String> canonicalizeInputValues(Map<Integer, String> inputValues) {
        if (inputValues == null || inputValues.isEmpty()) {
            return Map.of();
        }
        Map<Integer, String> canonicalValues = new LinkedHashMap<>();
        inputValues.forEach((fieldId, value) ->
                canonicalValues.put(fieldId, value == null ? null : value.trim()));
        return canonicalValues;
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
        String validationPattern = requiredField.getValidationPattern();
        if (validationPattern != null && !customerReference.matches(validationPattern)) {
            throw new IllegalArgumentException(
                    requiredField.getLabel() + " has an invalid format");
        }
        if ("TOPUPNET".equalsIgnoreCase(service.getBiller().getCode())
                && !customerReference.matches("^01[0125][0-9]{8}$")) {
            throw new IllegalArgumentException("Phone number has an invalid Egyptian mobile format");
        }
        return customerReference;
    }

    private record PreparedPayment(
            PaymentResponse existingResponse,
            RuntimeException rejection,
            String paymentReference,
            BillerAdapter.BillerPayRequest billerRequest
    ) {
    }
}