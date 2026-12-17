package com.paylink.paylink_backend.admin.config.dto;

import jakarta.validation.constraints.NotBlank;

public record UpdateSystemConfigRequest(
        @NotBlank(message = "configValue must not be blank")
        String configValue
) {
}