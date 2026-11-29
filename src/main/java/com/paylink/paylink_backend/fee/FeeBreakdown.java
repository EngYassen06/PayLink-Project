package com.paylink.paylink_backend.fee;

import java.math.BigDecimal;

public record FeeBreakdown(
        BigDecimal baseAmount,
        BigDecimal feeAmount,
        BigDecimal totalAmount
) {}