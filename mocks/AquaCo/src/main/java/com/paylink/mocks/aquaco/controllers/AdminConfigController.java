package com.paylink.mocks.aquaco.controllers;

import com.paylink.mocks.aquaco.config.SimulationConfig;
import com.paylink.mocks.aquaco.dtos.AdminConfigRequest;
import com.paylink.mocks.aquaco.dtos.AdminConfigResponse;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/admin/config")
public class AdminConfigController {

    private final SimulationConfig simulationConfig;

    public AdminConfigController(SimulationConfig simulationConfig) {
        this.simulationConfig = simulationConfig;
    }

    @GetMapping
    public ResponseEntity<AdminConfigResponse> getConfig() {
        return ResponseEntity.ok(new AdminConfigResponse(
                simulationConfig.getDelayMs(),
                simulationConfig.getFailureMode(),
                "Current simulation configuration"
        ));
    }

    @PatchMapping
    public ResponseEntity<AdminConfigResponse> updateConfig(@RequestBody AdminConfigRequest request) {
        if (request.delayMs() != null) {
            simulationConfig.setDelayMs(request.delayMs());
        }
        if (request.failureMode() != null) {
            simulationConfig.setFailureMode(request.failureMode());
        }
        return ResponseEntity.ok(new AdminConfigResponse(
                simulationConfig.getDelayMs(),
                simulationConfig.getFailureMode(),
                "Simulation configuration updated"
        ));
    }
}