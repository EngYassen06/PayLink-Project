package com.paylink.paylink_backend.integration;

import java.math.BigDecimal;

public record BillerPayRequest(
        Long paymentId,
        String paymentReference,
        String billerCode,
        String customerReference,
        BigDecimal amount
) {}