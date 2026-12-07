package com.paylink.paylink_backend.biller.dtos;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;

public record CreateBillerServiceRequest(
        @NotBlank(message = "Service code is required")
        @Size(max = 50, message = "Service code must not exceed 50 characters")
        String code,

        @NotBlank(message = "Service name is required")
        @Size(max = 100, message = "Service name must not exceed 100 characters")
        String name,

        @NotBlank(message = "Service category is required")
        @Size(max = 30, message = "Service category must not exceed 30 characters")
        String category,

        @NotNull(message = "Minimum amount is required")
        @DecimalMin(value = "0.00", inclusive = false, message = "Minimum amount must be greater than 0")
        BigDecimal minAmount,

        @NotNull(message = "Maximum amount is required")
        @DecimalMin(value = "0.00", inclusive = false, message = "Maximum amount must be greater than 0")
        BigDecimal maxAmount,

        @NotNull(message = "Fee rule ID is required")
        @Positive(message = "Fee rule ID must be greater than 0")
        Integer feeRuleId
) {
    @AssertTrue(message = "Minimum amount must not exceed maximum amount")
    public boolean isAmountRangeValid() {
        return minAmount == null || maxAmount == null || minAmount.compareTo(maxAmount) <= 0;
    }
}
