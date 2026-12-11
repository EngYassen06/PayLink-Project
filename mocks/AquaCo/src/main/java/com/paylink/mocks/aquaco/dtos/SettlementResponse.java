package com.paylink.mocks.aquaco.dtos;

import java.math.BigDecimal;
import java.util.List;

public record SettlementResponse(
        String currency,
        int totalPaidBills,
        BigDecimal totalCollectedAmount,
        List<PayWaterBillResponse> transactions
) {}