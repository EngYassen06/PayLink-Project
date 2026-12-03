package com.paylink.paylink_backend.support;

import jakarta.validation.constraints.Future;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.time.Instant;

public record BlockUserRequest(

        @NotBlank(message = "Reason is required")
        @Size(max = 500, message = "Reason cannot exceed 500 characters")
        String reason,

        @Future(message = "Block expiration must be in the future")
        Instant blockedUntil

) {}