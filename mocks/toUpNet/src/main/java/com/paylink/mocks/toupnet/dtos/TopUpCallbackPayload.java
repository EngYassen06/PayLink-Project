package com.paylink.mocks.toupnet.dtos;
import java.math.BigDecimal;
import java.time.Instant;

public record TopUpCallbackPayload(
        String paymentRef,
        String phoneNumber,
        String operator,
        BigDecimal amount,
        String currency,
        String status,
        String failureReason,
        Instant completedAt
) {}