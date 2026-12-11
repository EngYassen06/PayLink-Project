package com.paylink.mocks.aquaco.dtos;

import com.paylink.mocks.aquaco.common.FailureMode;

public record AdminConfigRequest(
        Long delayMs,
        FailureMode failureMode
) {}