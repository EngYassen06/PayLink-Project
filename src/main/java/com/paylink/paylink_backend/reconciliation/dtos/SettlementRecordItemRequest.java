package com.paylink.paylink_backend.reconciliation.dtos;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;

public record SettlementRecordItemRequest(
        @NotBlank(message = "Payment reference is required")
        @Size(max = 40, message = "Payment reference must not exceed 40 characters")
        String paymentReference,

        @NotNull(message = "Reported amount is required")
        @DecimalMin(value = "0.01", message = "Reported amount must be greater than 0")
        BigDecimal reportedAmount,

        @NotBlank(message = "Reported status is required")
        @Size(max = 30, message = "Reported status must not exceed 30 characters")
        String reportedStatus
) {
}