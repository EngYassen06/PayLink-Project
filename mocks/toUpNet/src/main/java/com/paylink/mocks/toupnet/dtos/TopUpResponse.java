package com.paylink.mocks.toupnet.dtos;
import java.math.BigDecimal;

public record TopUpResponse(
        String paymentRef,
        String phoneNumber,
        String operator,
        BigDecimal amount,
        String currency,
        String status,
        boolean callbackDelivered,
        String message
) {}