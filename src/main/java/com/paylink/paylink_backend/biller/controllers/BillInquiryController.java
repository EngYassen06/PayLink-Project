package com.paylink.paylink_backend.biller.controllers;

import com.paylink.paylink_backend.biller.dtos.BillInquiryRequest;
import com.paylink.paylink_backend.biller.dtos.BillInquiryResponse;
import com.paylink.paylink_backend.biller.services.BillInquiryService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/bills")
public class BillInquiryController {

    private final BillInquiryService billInquiryService;

    public BillInquiryController(BillInquiryService billInquiryService) {
        this.billInquiryService = billInquiryService;
    }

    @PostMapping("/inquiry")
    public ResponseEntity<BillInquiryResponse> inquire(
            @Valid @RequestBody BillInquiryRequest request) {
        return ResponseEntity.ok(billInquiryService.inquire(request));
    }
}