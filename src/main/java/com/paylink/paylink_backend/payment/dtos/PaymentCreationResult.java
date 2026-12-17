package com.paylink.paylink_backend.payment.dtos;

public record PaymentCreationResult(
        PaymentResponse response,
        boolean created
) {
}