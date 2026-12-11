package com.paylink.mocks.aquaco.dtos;

import java.math.BigDecimal;
import java.time.Instant;

public record PayWaterBillResponse(
        String billId,
        String accountNumber,
        String paymentRef,
        BigDecimal amount,
        String currency,
        String status,
        Instant paidAt,
        String message
) {}