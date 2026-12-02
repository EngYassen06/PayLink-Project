package com.paylink.paylink_backend.biller.dtos;

import jakarta.validation.constraints.NotNull;

public record UpdateBillerStatusRequest(
        @NotNull(message = "isActive status is required")
        Boolean isActive
) {}