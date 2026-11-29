package com.paylink.paylink_backend.integration;

import java.math.BigDecimal;
import java.util.UUID;

public record BillerPayRequest(
        Long paymentId,
        String billerCode,
        String customerReference,
        BigDecimal amount
) {}