package com.paylink.paylink_backend.fee;

import jakarta.validation.constraints.Size;

import java.time.Instant;

public record PromotionCreateRequest(
        Integer billerId,
        String name,
        Instant startsAt,
        Instant endsAt,
        Boolean isEnabled,
        @Size(max = 500, message = "Reason cannot exceed 500 characters")
        String reason
) {
    public PromotionCreateRequest(
            Integer billerId,
            String name,
            Instant startsAt,
            Instant endsAt,
            Boolean isEnabled) {
        this(billerId, name, startsAt, endsAt, isEnabled, null);
    }
}