package com.paylink.paylink_backend.payment.dtos;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;
import java.util.Map;

public record PaymentRequest(
        @NotNull(message = "Service ID is required")
        Integer serviceId,

        @NotNull(message = "Bill amount is required")
        @DecimalMin(value = "0.01", message = "Bill amount must be greater than zero")
        @Digits(integer = 16, fraction = 2, message = "Bill amount must have at most 16 integer and 2 fractional digits")
        BigDecimal billAmount,

        Integer promotionId,

        Map<Integer, String> inputValues,

        Integer agentId,

        Integer customerId
) {
    public PaymentRequest(
            Integer serviceId,
            BigDecimal billAmount,
            Integer promotionId,
            Map<Integer, String> inputValues
    ) {
        this(serviceId, billAmount, promotionId, inputValues, null, null);
    }

    public PaymentRequest(
            Integer serviceId,
            BigDecimal billAmount,
            Integer promotionId,
            Map<Integer, String> inputValues,
            Integer agentId
    ) {
        this(serviceId, billAmount, promotionId, inputValues, agentId, null);
    }
}
