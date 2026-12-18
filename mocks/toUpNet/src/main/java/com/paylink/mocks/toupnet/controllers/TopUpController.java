package com.paylink.mocks.toupnet.controllers;

import com.paylink.mocks.toupnet.dtos.TopUpRequest;
import com.paylink.mocks.toupnet.dtos.TopUpResponse;
import com.paylink.mocks.toupnet.services.TopUpService;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

@RestController
@RequestMapping("/api/v1/topups")
public class TopUpController {

    private final TopUpService topUpService;
    private final String apiSecret;

    public TopUpController(
            TopUpService topUpService,
            @Value("${biller.topupnet.api-secret:}") String apiSecret
    ) {
        this.topUpService = topUpService;
        this.apiSecret = apiSecret;
    }

    @PostMapping
    public ResponseEntity<TopUpResponse> topUp(
            @RequestHeader(value = "X-API-Key", required = false) String apiKey,
            @Valid @RequestBody TopUpRequest topUpRequest
    ) {
        if (!isAuthorized(apiKey)) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }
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

    private boolean isAuthorized(String apiKey) {
        return apiSecret != null
                && !apiSecret.isBlank()
                && apiKey != null
                && MessageDigest.isEqual(
                        apiSecret.getBytes(StandardCharsets.UTF_8),
                        apiKey.getBytes(StandardCharsets.UTF_8)
                );
    }
}