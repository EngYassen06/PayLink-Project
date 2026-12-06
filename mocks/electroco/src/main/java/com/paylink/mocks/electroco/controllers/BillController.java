
package com.paylink.mocks.electroco.controllers;

import com.paylink.mocks.electroco.models.Bill;
import com.paylink.mocks.electroco.services.BillService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;

@RestController
@RequestMapping("/api/bills")
public class BillController {

    private final BillService billService;

    public BillController(BillService billService) {
        this.billService = billService;
    }

    /**
     * Retrieve and generate an electricity bill.
     */
    @GetMapping("/{meterNumber}")
    public ResponseEntity<BillResponse> getBill(
            @PathVariable String meterNumber
    ) {

        Bill bill = billService.generateBill(meterNumber);

        if (bill == null) {
            return ResponseEntity.notFound().build();
        }

        BillResponse response = new BillResponse(
                bill.getMeterNumber(),
                bill.getCustomerName(),
                bill.getPreviousReading(),
                bill.getCurrentReading(),
                bill.getConsumption(),
                bill.getAmountDue(),
                bill.getStatus().name(),
                bill.getGeneratedAt()
        );

        return ResponseEntity.ok(response);
    }

    /**
     * Update the current meter reading.
     */
    @PutMapping("/{meterNumber}/reading")
    public ResponseEntity<BillResponse> updateReading(
            @PathVariable String meterNumber,
            @RequestBody UpdateReadingRequest request
    ) {

        Bill bill;
        try {
            bill = billService.updateReading(
                    meterNumber,
                    request.currentReading()
            );
        }
        catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().build();
        }

        BillResponse response = new BillResponse(
                bill.getMeterNumber(),
                bill.getCustomerName(),
                bill.getPreviousReading(),
                bill.getCurrentReading(),
                bill.getConsumption(),
                bill.getAmountDue(),
                bill.getStatus().name(),
                bill.getGeneratedAt()
        );

        return ResponseEntity.ok(response);
    }

    public record BillResponse(
            String meterNumber,
            String customerName,
            BigDecimal previousReading,
            BigDecimal currentReading,
            BigDecimal consumption,
            BigDecimal amountDue,
            String status,
            java.time.LocalDateTime generatedAt
    ) {}

    public record UpdateReadingRequest(
            BigDecimal currentReading
    ) {}
}
