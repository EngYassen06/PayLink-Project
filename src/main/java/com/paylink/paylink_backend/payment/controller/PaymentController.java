package com.paylink.paylink_backend.payment.controller;

import com.paylink.paylink_backend.payment.dtos.PaymentCreationResult;
import com.paylink.paylink_backend.payment.dtos.PaymentRequest;
import com.paylink.paylink_backend.payment.dtos.PaymentResponse;
import com.paylink.paylink_backend.payment.service.PaymentService;
import jakarta.validation.Valid;
import lombok.AllArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/payments")
@AllArgsConstructor
public class PaymentController {
    private final PaymentService paymentService;

    @PostMapping
    @PreAuthorize("hasAnyRole('CUSTOMER', 'AGENT')")
    public ResponseEntity<PaymentResponse> createPayment(
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @Valid @RequestBody PaymentRequest request,
            Authentication authentication
    ) {
        PaymentCreationResult result = paymentService.createPaymentWithStatus(
                idempotencyKey,
                request,
                authentication.getName()
        );
        HttpStatus status = result.created() ? HttpStatus.CREATED : HttpStatus.OK;
        return ResponseEntity.status(status).body(result.response());
    }

    @GetMapping("/{paymentReference}")
    @PreAuthorize("hasAnyRole('CUSTOMER', 'AGENT')")
    public ResponseEntity<PaymentResponse> getPayment(
            @PathVariable String paymentReference,
            Authentication authentication
    ) {
        String email = authentication.getName();
        return ResponseEntity.ok(paymentService.getPayment(paymentReference, email));
    }

    @GetMapping
    @PreAuthorize("hasAnyRole('CUSTOMER', 'AGENT')")
    public ResponseEntity<List<PaymentResponse>> getPaymentHistory(Authentication authentication) {
        return ResponseEntity.ok(paymentService.getPaymentsByCustomerEmail(authentication.getName()));
    }
}