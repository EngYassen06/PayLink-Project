package com.paylink.paylink_backend.admin.config.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record UpdateSystemConfigRequest(
        @NotBlank(message = "configValue must not be blank")
        @Size(max = 500, message = "configValue must not exceed 500 characters")
        String configValue
) {
}