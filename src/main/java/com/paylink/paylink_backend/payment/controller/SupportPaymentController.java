package com.paylink.paylink_backend.payment.controller;

import com.paylink.paylink_backend.payment.dtos.PaymentLookupResponse;
import com.paylink.paylink_backend.payment.service.PaymentService;
import lombok.AllArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/support/payments")
@AllArgsConstructor
public class SupportPaymentController {

    private final PaymentService paymentService;

    @GetMapping("/{paymentReference}")
    @PreAuthorize("hasAnyRole('SUPPORT', 'ADMIN')")
    public ResponseEntity<PaymentLookupResponse> getPaymentWithHistory(
            @PathVariable String paymentReference) {

        return ResponseEntity.ok(
                paymentService.getPaymentWithHistory(paymentReference)
        );
    }
}