package com.paylink.mocks.electroco.controllers;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.paylink.mocks.electroco.common.BadRequestException;
import com.paylink.mocks.electroco.common.SignatureVerifier;
import com.paylink.mocks.electroco.models.Bill;
import com.paylink.mocks.electroco.services.BillService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;

@RestController
@RequestMapping("/api/v2/bills")
public class BillController {

    private final BillService billService;
    private final SignatureVerifier signatureVerifier;

    public BillController(BillService billService, SignatureVerifier signatureVerifier) {
        this.billService = billService;
        this.signatureVerifier = signatureVerifier;
    }

    @GetMapping("/{meter_id}")
    public ResponseEntity<BillResponse> getBill(
            @RequestHeader(value = "X-ElectroCo-Signature", required = false) String signature,
            @PathVariable("meter_id") String meterId,
            HttpServletRequest httpRequest
    ) {
        if (!signatureVerifier.verifyGet(signature, httpRequest.getRequestURI())) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }
        Bill bill = billService.generateBill(meterId);

        return ResponseEntity.ok(new BillResponse(
                bill.getMeterNumber(),
                bill.getCustomerName(),
                bill.getAmountDue().movePointRight(2).longValueExact(),
                "EGP",
                bill.getStatus().name()
        ));
    }

    @PutMapping("/{meter_id}/reading")
    public ResponseEntity<BillResponse> updateReading(
            @PathVariable("meter_id") String meterId,
            @Valid @RequestBody UpdateReadingRequest request
    ) {
        try {
            Bill bill = billService.updateReading(meterId, request.currentReading());
            return ResponseEntity.ok(new BillResponse(
                    bill.getMeterNumber(),
                    bill.getCustomerName(),
                    bill.getAmountDue().movePointRight(2).longValueExact(),
                    "EGP",
                    bill.getStatus().name()
            ));
        } catch (IllegalArgumentException e) {
            throw new BadRequestException(e.getMessage());
        }
    }

    public record BillResponse(
            @JsonProperty("meter_id")
            String meterId,

            @JsonProperty("subscriber_name")
            String subscriberName,

            @JsonProperty("amount_due_piasters")
            long amountDuePiasters,

            String currency,
            String status
    ) {}

    public record UpdateReadingRequest(
            @NotNull(message = "currentReading is required")
            BigDecimal currentReading
    ) {}
}
