package com.paylink.mocks.electroco.controllers;

import com.paylink.mocks.electroco.dtos.SettlementResponse;
import com.paylink.mocks.electroco.services.SettlementService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/settlement")
public class SettlementController {
    private final SettlementService settlementService;

    public SettlementController(SettlementService settlementService) {
        this.settlementService = settlementService;
    }

    @GetMapping
    public ResponseEntity<SettlementResponse> getSettlement() {
        return ResponseEntity.ok(settlementService.generateSettlement());
    }
}