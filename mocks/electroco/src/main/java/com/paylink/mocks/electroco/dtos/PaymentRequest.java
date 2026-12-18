package com.paylink.mocks.electroco.dtos;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

public record PaymentRequest(
        @JsonProperty("transaction_ref")
        @NotBlank(message = "transaction_ref is required")
        String transactionRef,

        @JsonProperty("meter_id")
        @NotBlank(message = "meter_id is required")
        String meterId,

        @JsonProperty("amount_piasters")
        @NotNull(message = "amount_piasters is required")
        @Min(value = 1, message = "amount_piasters must be greater than zero")
        Long amountPiasters
) {}
