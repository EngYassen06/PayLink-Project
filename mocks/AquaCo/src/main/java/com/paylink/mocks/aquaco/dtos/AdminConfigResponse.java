package com.paylink.mocks.aquaco.dtos;

import com.paylink.mocks.aquaco.common.FailureMode;

public record AdminConfigResponse(
        long delayMs,
        FailureMode failureMode,
        String message
) {}