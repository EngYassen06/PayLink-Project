package com.paylink.paylink_backend.wallet;

import java.math.BigDecimal;

public record WalletSummaryResponse(
        Integer walletId,
        Integer userId,
        String currency,
        BigDecimal availableBalance,
        BigDecimal heldBalance
) {
}