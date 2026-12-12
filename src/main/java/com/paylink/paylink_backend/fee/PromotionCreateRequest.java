package com.paylink.paylink_backend.fee;

import java.time.Instant;

public record PromotionCreateRequest(
        Integer billerId,
        String name,
        Instant startsAt,
        Instant endsAt,
        Boolean isEnabled
) {}