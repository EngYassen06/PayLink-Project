package com.paylink.paylink_backend.biller.dtos;

import jakarta.validation.constraints.NotNull;
import lombok.Data;

@Data
public class UpdateBillerStatusRequest {

    @NotNull(message = "isActive status is required")
    private Boolean isActive;
}