package com.paylink.mocks.toupnet.dtos;

import com.paylink.mocks.toupnet.common.FailureMode;

public record AdminConfigResponse(
        long delayMs,
        FailureMode failureMode,
        String message
) {}