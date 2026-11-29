package com.paylink.paylink_backend.common.event;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record PaymentCompletedEvent(
        Long paymentId,
        Long userId,
        String billerCode,
        BigDecimal amount,
        BigDecimal fee,
        String billerReference,
        Instant completedAt
) {}