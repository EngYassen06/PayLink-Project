package com.paylink.paylink_backend.payment.dtos;

import com.paylink.paylink_backend.common.entity.Payment;

import java.math.BigDecimal;
import java.time.Instant;

public record PaymentResponse(
        String paymentReference,
        String status,
        BigDecimal amount,
        BigDecimal fee,
        BigDecimal totalAmount,
        String message,
        Instant createdAt
) {
    public static PaymentResponse from(Payment payment) {
        String msg = payment.getFailureMessage() != null
                ? payment.getFailureMessage()
                : "Payment " + payment.getStatus().toLowerCase();

        return new PaymentResponse(
                payment.getPaymentReference(),
                payment.getStatus(),
                payment.getBillAmount(),
                payment.getFeeAmount(),
                payment.getBillAmount().add(payment.getFeeAmount()),
                msg,
                payment.getCreatedAt()
        );
    }
}