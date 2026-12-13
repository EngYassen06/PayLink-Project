package com.paylink.mocks.toupnet.dtos;

import com.paylink.mocks.toupnet.common.FailureMode;

public record AdminConfigRequest(
        Long delayMs,
        FailureMode failureMode
) {}