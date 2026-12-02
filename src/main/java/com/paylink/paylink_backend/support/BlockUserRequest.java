package com.paylink.paylink_backend.support;

import java.time.Instant;

public record BlockUserRequest(
        String reason,
        Instant blockedUntil
) {}