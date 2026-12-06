package com.paylink.mocks.electroco.controllers;

import com.paylink.mocks.electroco.dtos.PaymentRequest;
import com.paylink.mocks.electroco.dtos.PaymentResponse;
import com.paylink.mocks.electroco.services.PaymentService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/payments")
public class PaymentController {
    private final PaymentService paymentService;

    public PaymentController(PaymentService paymentService) {
        this.paymentService = paymentService;
    }

    @PostMapping
    public ResponseEntity<PaymentResponse> submitPayment(@Valid @RequestBody PaymentRequest request) {
        return ResponseEntity.ok(paymentService.processPayment(request));
    }

    @GetMapping("/{paymentRef}")
    public ResponseEntity<PaymentResponse> getPaymentStatus(@PathVariable String paymentRef) {
        return ResponseEntity.ok(paymentService.getPaymentStatus(paymentRef));
    }
}