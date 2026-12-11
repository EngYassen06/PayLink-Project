package com.paylink.paylink_backend.payment.dtos;

import java.util.List;

public record PaymentLookupResponse(
        PaymentResponse payment,
        List<PaymentStatusHistoryResponse> statusHistory
) {
}