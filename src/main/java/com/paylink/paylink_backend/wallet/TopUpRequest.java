package com.paylink.paylink_backend.wallet;

import com.paylink.paylink_backend.common.entity.TopUpMethod;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;

public record TopUpRequest(
        @NotNull(message = "Amount is required")
        @DecimalMin(value = "1.00", message = "Minimum top-up amount is 1.00 EGP")
        BigDecimal amount,

        @NotNull(message = "Top-up method is required")
        TopUpMethod method,

        Integer agentId
) {
}