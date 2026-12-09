package com.paylink.mocks.electroco.controllers;

import com.paylink.mocks.electroco.common.BadRequestException;
import com.paylink.mocks.electroco.models.Bill;
import com.paylink.mocks.electroco.services.BillService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;

@RestController
@RequestMapping("/api/v1/bills")
public class BillController {

    private final BillService billService;

    public BillController(BillService billService) {
        this.billService = billService;
    }

    @GetMapping("/{meterNumber}")
    public ResponseEntity<BillResponse> getBill(@PathVariable String meterNumber) {
        Bill bill = billService.generateBill(meterNumber);

        return ResponseEntity.ok(new BillResponse(
                bill.getMeterNumber(),
                bill.getCustomerName(),
                bill.getAmountDue(),
                "EGP",
                bill.getStatus().name()
        ));
    }

    @PutMapping("/{meterNumber}/reading")
    public ResponseEntity<BillResponse> updateReading(
            @PathVariable String meterNumber,
            @Valid @RequestBody UpdateReadingRequest request
    ) {
        try {
            Bill bill = billService.updateReading(meterNumber, request.currentReading());
            return ResponseEntity.ok(new BillResponse(
                    bill.getMeterNumber(),
                    bill.getCustomerName(),
                    bill.getAmountDue(),
                    "EGP",
                    bill.getStatus().name()
            ));
        } catch (IllegalArgumentException e) {
            throw new BadRequestException(e.getMessage());
        }
    }

    public record BillResponse(
            String meterNumber,
            String customerName,
            BigDecimal amountDue,
            String currency,
            String status
    ) {}

    public record UpdateReadingRequest(
            @NotNull(message = "currentReading is required")
            BigDecimal currentReading
    ) {}
}