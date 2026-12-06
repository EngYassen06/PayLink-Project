package com.paylink.mocks.electroco.services;

import com.paylink.mocks.electroco.config.SimulationConfig;
import com.paylink.mocks.electroco.dtos.UpdateSimulationConfigRequest;
import org.springframework.stereotype.Service;

import java.util.Map;

@Service
public class SimulationService {
    private final SimulationConfig config;

    public SimulationService(SimulationConfig config) {
        this.config = config;
    }

    public Map<String, Object> getConfig() {
        return Map.of(
                "delayMs", config.getDelayMs(),
                "failureMode", config.getFailureMode()
        );
    }

    public Map<String, Object> updateConfig(UpdateSimulationConfigRequest request) {
        if (request.delayMs() != null) {
            config.setDelayMs(request.delayMs());
        }
        if (request.failureMode() != null) {
            config.setFailureMode(request.failureMode());
        }
        return Map.of(
                "delayMs", config.getDelayMs(),
                "failureMode", config.getFailureMode(),
                "message", "Simulation configuration updated"
        );
    }

    public void applyConfiguredDelay() {
        long delay = config.getDelayMs();
        if (delay > 0) {
            try {
                Thread.sleep(delay);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }
}