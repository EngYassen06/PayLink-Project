package com.paylink.mocks.toupnet.dtos;

import java.math.BigDecimal;
import java.util.List;

public record SettlementResponse(
        String currency,
        int totalTransactions,
        int successfulTransactions,
        int failedTransactions,
        int pendingTransactions,
        BigDecimal totalSuccessfulAmount,
        List<TopUpResponse> transactions
) {}