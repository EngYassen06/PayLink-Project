package com.paylink.mocks.aquaco.dtos;

import java.math.BigDecimal;
import java.time.LocalDate;

public record WaterBillResponse(
        String billId,
        String accountNumber,
        String subscriberName,
        String address,
        double consumptionCubicMeters,
        BigDecimal amount,
        String currency,
        String billingPeriod,
        LocalDate dueDate,
        String status
) {}