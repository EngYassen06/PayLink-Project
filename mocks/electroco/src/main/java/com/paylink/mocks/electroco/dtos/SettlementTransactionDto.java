package com.paylink.mocks.electroco.dtos;

import com.paylink.mocks.electroco.models.enums.PaymentStatus;
import java.math.BigDecimal;
import java.time.LocalDateTime;

public record SettlementTransactionDto(
        String paymentRef,
        String meterNumber,
        BigDecimal amount,
        PaymentStatus status,
        LocalDateTime createdAt
) {}