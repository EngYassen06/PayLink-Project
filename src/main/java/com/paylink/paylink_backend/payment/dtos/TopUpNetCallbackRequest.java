package com.paylink.paylink_backend.payment.dtos;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;
import java.time.Instant;

public record TopUpNetCallbackRequest(
        @NotBlank String paymentRef,
        @NotBlank String phoneNumber,
        @NotBlank String operator,
        @NotNull BigDecimal amount,
        @NotBlank String currency,
        @NotBlank String status,
        String failureReason,
        @NotNull Instant completedAt
) {}
