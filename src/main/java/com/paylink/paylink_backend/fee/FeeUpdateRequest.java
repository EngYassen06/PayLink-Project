package com.paylink.paylink_backend.fee;

import java.math.BigDecimal;
import java.util.List;

public record FeeUpdateRequest(
        Integer id,
        BigDecimal fixedAmount,
        BigDecimal percentageRate,
        BigDecimal minFee,
        List<TierRequest> tiers
) {
    public record TierRequest(
            BigDecimal upperBound,
            BigDecimal feeAmount
    ) {}
}