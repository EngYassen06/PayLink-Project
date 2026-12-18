package com.paylink.mocks.electroco.controllers;

import com.paylink.mocks.electroco.common.SignatureVerifier;
import com.paylink.mocks.electroco.dtos.PaymentRequest;
import com.paylink.mocks.electroco.dtos.PaymentResponse;
import com.paylink.mocks.electroco.services.PaymentService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Validator;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

@RestController
@RequestMapping("/api/v2/payments")
public class PaymentController {
    private final PaymentService paymentService;
    private final SignatureVerifier signatureVerifier;
    private final ObjectMapper objectMapper;
    private final Validator validator;

    public PaymentController(
            PaymentService paymentService,
            SignatureVerifier signatureVerifier,
            ObjectMapper objectMapper,
            Validator validator
    ) {
        this.paymentService = paymentService;
        this.signatureVerifier = signatureVerifier;
        this.objectMapper = objectMapper;
        this.validator = validator;
    }

    @PostMapping
    public ResponseEntity<PaymentResponse> submitPayment(
            @RequestHeader(value = "X-ElectroCo-Signature", required = false) String signature,
            @RequestBody byte[] body
    ) {
        if (!signatureVerifier.verify(signature, body)) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }

        PaymentRequest request;
        try {
            request = objectMapper.readValue(body, PaymentRequest.class);
        } catch (JacksonException ex) {
            return ResponseEntity.badRequest().build();
        }
        if (!validator.validate(request).isEmpty()) {
            return ResponseEntity.badRequest().build();
        }

        return ResponseEntity.ok(paymentService.processPayment(request));
    }

    @GetMapping("/{transaction_ref}")
    public ResponseEntity<PaymentResponse> getPaymentStatus(
            @RequestHeader(value = "X-ElectroCo-Signature", required = false) String signature,
            @PathVariable("transaction_ref") String transactionRef,
            HttpServletRequest httpRequest
    ) {
        if (!signatureVerifier.verifyGet(signature, httpRequest.getRequestURI())) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }
        return ResponseEntity.ok(paymentService.getPaymentStatus(transactionRef));
    }
}
