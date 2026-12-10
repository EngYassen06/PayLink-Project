package com.paylink.paylink_backend.wallet;

public record PaymentRefInfo(
        Long paymentId,
        Integer customerId,
        Integer walletId
) {
}