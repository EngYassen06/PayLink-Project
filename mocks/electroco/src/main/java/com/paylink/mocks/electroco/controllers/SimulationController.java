package com.paylink.mocks.electroco.controllers;

import com.paylink.mocks.electroco.dtos.UpdateSimulationConfigRequest;
import com.paylink.mocks.electroco.services.SimulationService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/v1/admin/config")
public class SimulationController {
    private final SimulationService simulationService;

    public SimulationController(SimulationService simulationService) {
        this.simulationService = simulationService;
    }

    @GetMapping
    public ResponseEntity<Map<String, Object>> getConfig() {
        return ResponseEntity.ok(simulationService.getConfig());
    }

    @PatchMapping
    public ResponseEntity<Map<String, Object>> updateConfig(@Valid @RequestBody UpdateSimulationConfigRequest request) {
        return ResponseEntity.ok(simulationService.updateConfig(request));
    }
}