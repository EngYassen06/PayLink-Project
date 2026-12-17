package com.paylink.paylink_backend.payment.controller;

import com.paylink.paylink_backend.payment.dtos.TopUpNetCallbackRequest;
import com.paylink.paylink_backend.payment.dtos.TopUpNetCallbackResponse;
import com.paylink.paylink_backend.payment.service.TopUpNetCallbackService;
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

    private final TopUpNetCallbackService callbackService;

    @PostMapping("/topupnet")
    public ResponseEntity<TopUpNetCallbackResponse> handleTopUpNetCallback(
            @Valid @RequestBody TopUpNetCallbackRequest request) {
        return ResponseEntity.ok(callbackService.handleCallback(request));
    }
}