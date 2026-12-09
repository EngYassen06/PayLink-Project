package com.paylink.mocks.electroco.dtos;

import com.paylink.mocks.electroco.models.enums.PaymentStatus;
import java.math.BigDecimal;

public record PaymentResponse(
        String paymentRef,
        String meterNumber,
        BigDecimal amount,
        String currency,
        PaymentStatus status,
        String message
) {}