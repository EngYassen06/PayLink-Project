package com.paylink.mocks.aquaco.controllers;

import com.paylink.mocks.aquaco.dtos.PayWaterBillRequest;
import com.paylink.mocks.aquaco.dtos.PayWaterBillResponse;
import com.paylink.mocks.aquaco.dtos.WaterBillResponse;
import com.paylink.mocks.aquaco.services.WaterBillService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/bills")
public class WaterBillController {

    private final WaterBillService waterBillService;

    public WaterBillController(WaterBillService waterBillService) {
        this.waterBillService = waterBillService;
    }

    @GetMapping("/{accountNumber}")
    public ResponseEntity<WaterBillResponse> getBill(@PathVariable String accountNumber) {
        return ResponseEntity.ok(waterBillService.getBillByAccountNumber(accountNumber));
    }

    @PostMapping("/{billId}/pay")
    public ResponseEntity<PayWaterBillResponse> payBill(
            @PathVariable String billId,
            @Valid @RequestBody PayWaterBillRequest request
    ) {
        return ResponseEntity.ok(waterBillService.payBill(billId, request));
    }
}