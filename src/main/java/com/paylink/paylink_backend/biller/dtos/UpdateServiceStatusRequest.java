package com.paylink.paylink_backend.biller.dtos;

import jakarta.validation.constraints.NotNull;

public record UpdateServiceStatusRequest(
        @NotNull(message = "isActive status is required")
        Boolean isActive
) {
}
