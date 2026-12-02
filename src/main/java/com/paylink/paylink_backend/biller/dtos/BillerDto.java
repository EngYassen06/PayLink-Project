package com.paylink.paylink_backend.biller.dtos;

import java.time.Instant;

public record BillerDto(
        Integer id,
        String code,
        String name,
        String integrationType,
        Boolean isActive,
        Integer timeoutSeconds,
        Integer callbackWaitSeconds,
        Instant createdAt
) {
}