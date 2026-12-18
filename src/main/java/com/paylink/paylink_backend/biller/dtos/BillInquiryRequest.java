package com.paylink.paylink_backend.biller.dtos;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;
import java.util.Map;

public record BillInquiryRequest(
        @NotNull(message = "Biller ID is required")
        Integer billerId,

        @NotNull(message = "Service ID is required")
        Integer serviceId,

        Map<Integer, String> inputValues,

        @DecimalMin(value = "0.01", message = "Amount must be greater than zero")
        BigDecimal amount
) {}