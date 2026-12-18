package com.paylink.paylink_backend.payment.dtos;

import com.fasterxml.jackson.annotation.JsonAlias;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.Instant;

public record TopUpNetCallbackRequest(
        @NotBlank(message = "paymentRef is required")
        @Size(max = 40, message = "paymentRef must not exceed 40 characters")
        @JsonAlias("paymentReference")
        String paymentRef,

        @NotBlank(message = "phoneNumber is required")
        String phoneNumber,

        @NotBlank(message = "operator is required")
        String operator,

        @NotNull(message = "amount is required")
        BigDecimal amount,

        @NotBlank(message = "currency is required")
        String currency,

        @NotBlank(message = "status is required")
        String status,

        @Size(max = 500, message = "failureReason must not exceed 500 characters")
        String failureReason,

        @NotNull(message = "completedAt is required")
        Instant completedAt,

        @Size(max = 100, message = "billerReference must not exceed 100 characters")
        @JsonAlias("billerRef")
        String billerReference,

        @Size(max = 200, message = "eventId must not exceed 200 characters")
        String eventId
) {
}
