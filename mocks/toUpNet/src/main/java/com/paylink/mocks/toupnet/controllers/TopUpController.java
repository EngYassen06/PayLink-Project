package com.paylink.mocks.toupnet.controllers;

import com.paylink.mocks.toupnet.dtos.TopUpRequest;
import com.paylink.mocks.toupnet.dtos.TopUpResponse;
import com.paylink.mocks.toupnet.services.TopUpService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/topups")
public class TopUpController {

    private final TopUpService topUpService;

    public TopUpController(TopUpService topUpService) {
        this.topUpService = topUpService;
    }

    @PostMapping
    public ResponseEntity<TopUpResponse> topUp(@Valid @RequestBody TopUpRequest topUpRequest) {
        TopUpResponse response = topUpService.initiateTopUp(topUpRequest);
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(response);
    }

    @GetMapping("/{paymentRef}")
    public ResponseEntity<TopUpResponse> getStatus(@PathVariable String paymentRef) {
        return ResponseEntity.ok(topUpService.getTopUpStatus(paymentRef));
    }

    @PostMapping("/{paymentRef}/callback")
    public ResponseEntity<Void> replayCallback(@PathVariable String paymentRef) {
        topUpService.replayCallback(paymentRef);
        return ResponseEntity.accepted().build();
    }
}