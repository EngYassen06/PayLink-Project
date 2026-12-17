package com.paylink.paylink_backend.fee;

import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.util.List;

public record FeeUpdateRequest(
        Integer id,
        BigDecimal fixedAmount,
        BigDecimal percentageRate,
        BigDecimal minFee,
        List<TierRequest> tiers,
        @Size(max = 500, message = "Reason cannot exceed 500 characters")
        String reason
) {
    public FeeUpdateRequest(
            Integer id,
            BigDecimal fixedAmount,
            BigDecimal percentageRate,
            BigDecimal minFee,
            List<TierRequest> tiers) {
        this(id, fixedAmount, percentageRate, minFee, tiers, null);
    }

    public record TierRequest(
            BigDecimal upperBound,
            BigDecimal feeAmount
    ) {
    }
}