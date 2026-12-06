package com.paylink.mocks.electroco.dtos;

import com.paylink.mocks.electroco.common.FailureMode;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

public record UpdateSimulationConfigRequest(
        @Min(value = 0, message = "delayMs must be non-negative")
        @Max(value = 60000, message = "delayMs cannot exceed 60000ms")
        Long delayMs,

        FailureMode failureMode
) {}