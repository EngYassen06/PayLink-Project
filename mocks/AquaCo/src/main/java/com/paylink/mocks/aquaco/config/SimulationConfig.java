package com.paylink.mocks.aquaco.config;

import org.springframework.stereotype.Component;
import java.util.concurrent.ThreadLocalRandom;

@Component
public class SimulationConfig {

    public enum FailureMode {
        NORMAL,
        ALWAYS_FAIL
    }

    private volatile Long delayMs = null;
    private volatile FailureMode failureMode = FailureMode.NORMAL;

    public long resolveEffectiveDelayMs() {
        if (delayMs != null) {
            return delayMs;
        }
        return ThreadLocalRandom.current().nextLong(2000, 4001);
    }

    public Long getConfiguredDelayMs() {
        return delayMs;
    }

    public void setDelayMs(Long delayMs) {
        if (delayMs != null && delayMs < 0) {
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
        this.delayMs = null;
        this.failureMode = FailureMode.NORMAL;
    }
}