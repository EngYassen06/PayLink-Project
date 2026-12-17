package com.paylink.paylink_backend.payment.controller;

import com.paylink.paylink_backend.payment.dtos.TopUpNetCallbackRequest;
import com.paylink.paylink_backend.payment.service.PaymentService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/callbacks")
@RequiredArgsConstructor
public class TopUpNetCallbackController {

    private final PaymentService paymentService;

    @PostMapping("/topupnet")
    public ResponseEntity<Void> receiveCallback(
            @Valid @RequestBody TopUpNetCallbackRequest callback
    ) {
        paymentService.processTopUpNetCallback(callback);
        return ResponseEntity.ok().build();
    }
}
