package com.paylink.mocks.electroco.dtos;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.paylink.mocks.electroco.models.enums.PaymentStatus;

public record PaymentResponse(
        @JsonProperty("transaction_ref")
        String transactionRef,

        @JsonProperty("meter_id")
        String meterId,

        @JsonProperty("amount_piasters")
        long amountPiasters,

        String currency,
        PaymentStatus status,
        String message
) {}
