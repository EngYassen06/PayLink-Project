package com.paylink.paylink_backend.admin.config.dto;

import java.time.LocalDateTime;

public record SystemConfigResponse(
        String configKey,
        String configValue,
        String valueType,
        String description,
        Integer updatedBy,
        LocalDateTime updatedAt
) {
}