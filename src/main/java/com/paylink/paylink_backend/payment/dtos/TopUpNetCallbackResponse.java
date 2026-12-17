package com.paylink.paylink_backend.payment.dtos;

public record TopUpNetCallbackResponse(
        String paymentReference,
        String status,
        boolean duplicate,
        String message
) {
}