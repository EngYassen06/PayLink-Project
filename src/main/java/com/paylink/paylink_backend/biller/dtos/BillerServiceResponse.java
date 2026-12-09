package com.paylink.paylink_backend.biller.dtos;

import java.math.BigDecimal;

public record BillerServiceResponse(
        Integer id,
        String code,
        String name,
        String category,
        BigDecimal minAmount,
        BigDecimal maxAmount,
        boolean isActive
) {
}
