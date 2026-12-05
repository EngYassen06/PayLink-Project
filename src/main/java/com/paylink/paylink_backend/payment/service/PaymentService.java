package com.paylink.paylink_backend.payment.service;

import com.paylink.paylink_backend.common.entity.Payment;
import com.paylink.paylink_backend.common.exception.ResourceNotFoundException;
import com.paylink.paylink_backend.fraud.service.FraudService;
import com.paylink.paylink_backend.payment.dtos.PaymentRequest;
import com.paylink.paylink_backend.payment.dtos.PaymentResponse;
import com.paylink.paylink_backend.payment.repository.OutboxEventRepository;
import com.paylink.paylink_backend.payment.repository.PaymentInputValueRepository;
import com.paylink.paylink_backend.payment.repository.PaymentRepository;
import com.paylink.paylink_backend.payment.repository.PaymentStatusHistoryRepository;
import lombok.AllArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.web.bind.annotation.PathVariable;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

@Service
@AllArgsConstructor
public class PaymentService {
    private final PaymentRepository paymentRepository;
    private final PaymentInputValueRepository paymentInputValueRepository;
    private final OutboxEventRepository outboxEventRepository;
    private final PaymentStatusHistoryRepository paymentStatusHistoryRepository;
    private final FraudService fraudService;

    public PaymentResponse getPayment(String paymentReference, String email) {
        Payment payment = paymentRepository
                .findByPaymentReferenceAndCustomerEmail(paymentReference, email)
                .orElseThrow(() -> new ResourceNotFoundException("Payment not found"));
        return PaymentResponse.from(payment);
    }
    public List<PaymentResponse> getPaymentsByCustomerEmail(String email) {
        return paymentRepository.findByCustomerEmailOrderByCreatedAtDesc(email)
                .stream()
                .map(PaymentResponse::from)
                .collect(Collectors.toList());
    }
    public PaymentResponse createPayment(String idempotencyKey
            , PaymentRequest request , String email) {
        Optional<Payment> existingPayment =
                paymentRepository.findByIdempotencyKeyAndCustomerEmail(idempotencyKey, email);

        if (existingPayment.isPresent()) {
            return PaymentResponse.from(existingPayment.get());
        }
        Integer userId = existingPayment.get().getCustomer().getUserId();
        BigDecimal amount = existingPayment.get().getBillAmount();
        fraudService.validatePayment(userId, amount);

    }
}
