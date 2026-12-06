package com.paylink.mocks.electroco.config;

import com.paylink.mocks.electroco.common.FailureMode;
import org.springframework.stereotype.Component;

import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

@Component
public class SimulationConfig {
    private final AtomicLong delayMs = new AtomicLong(0);
    private final AtomicReference<FailureMode> failureMode = new AtomicReference<>(FailureMode.NORMAL);

    public long getDelayMs() {
        return delayMs.get();
    }

    public void setDelayMs(long delay) {
        this.delayMs.set(delay);
    }

    public FailureMode getFailureMode() {
        return failureMode.get();
    }

    public void setFailureMode(FailureMode mode) {
        this.failureMode.set(mode);
    }
}