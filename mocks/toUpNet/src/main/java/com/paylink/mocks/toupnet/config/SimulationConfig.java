package com.paylink.mocks.toupnet.config;

import com.paylink.mocks.toupnet.common.FailureMode;
import org.springframework.stereotype.Component;

@Component
public class SimulationConfig {

    private volatile long delayMs = 0;
    private volatile FailureMode failureMode = FailureMode.NORMAL;

    public long getDelayMs() {
        return delayMs;
    }

    public void setDelayMs(long delayMs) {
        if (delayMs < 0) {
            throw new IllegalArgumentException("delayMs cannot be negative");
        }
        this.delayMs = delayMs;
    }

    public FailureMode getFailureMode() {
        return failureMode;
    }

    public void setFailureMode(FailureMode failureMode) {
        if (failureMode != null) {
            this.failureMode = failureMode;
        }
    }

    public void reset() {
        this.delayMs = 0;
        this.failureMode = FailureMode.NORMAL;
    }
}