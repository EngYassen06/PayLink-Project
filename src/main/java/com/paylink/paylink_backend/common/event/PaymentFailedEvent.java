package com.paylink.paylink_backend.common.event;

import java.math.BigDecimal;
import java.time.Instant;

public record PaymentFailedEvent(
        Long paymentId,
        Long userId,
        String billerCode,
        BigDecimal amount,
        String reason,
        Instant failedAt
) {}