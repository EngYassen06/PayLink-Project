package com.paylink.mocks.electroco.dtos;

import java.math.BigDecimal;
import java.util.List;

public record SettlementResponse(
        String currency,
        int totalTransactions,
        int successfulTransactions,
        int failedTransactions,
        BigDecimal totalSuccessfulAmount,
        List<SettlementTransactionDto> transactions
) {}