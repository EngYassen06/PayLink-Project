package com.paylink.paylink_backend.biller.dtos;


import java.math.BigDecimal;
import java.util.List;

public record ServiceDto(
        Integer id,
        String name,
        String category,
        BigDecimal minAmount,
        BigDecimal maxAmount,
        boolean isActive,
        List<ServiceInputFieldDto> inputFields
) {}
