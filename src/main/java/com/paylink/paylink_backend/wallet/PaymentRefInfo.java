package com.paylink.paylink_backend.wallet;

import java.math.BigDecimal;

public record PaymentRefInfo(
        Long paymentId,
        Integer customerId,
        Integer walletId,
        BigDecimal feeAmount
) {
    public PaymentRefInfo(Long paymentId, Integer customerId, Integer walletId) {
        this(paymentId, customerId, walletId, BigDecimal.ZERO);
    }
}
