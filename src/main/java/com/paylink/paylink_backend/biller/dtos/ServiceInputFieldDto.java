package com.paylink.paylink_backend.biller.dtos;

public record ServiceInputFieldDto(
        Integer id,
        String fieldKey,
        String label,
        String dataType,
        Boolean required,
        String validationPattern,
        Integer displayOrder
) {}