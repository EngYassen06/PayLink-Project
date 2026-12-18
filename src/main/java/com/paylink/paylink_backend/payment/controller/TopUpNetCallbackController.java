package com.paylink.paylink_backend.payment.controller;

import com.paylink.paylink_backend.payment.dtos.TopUpNetCallbackRequest;
import com.paylink.paylink_backend.payment.dtos.TopUpNetCallbackResponse;
import com.paylink.paylink_backend.payment.service.TopUpNetCallbackService;
import jakarta.validation.Validator;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.HexFormat;

@RestController
@RequestMapping("/api/callbacks")
public class TopUpNetCallbackController {

    private final TopUpNetCallbackService callbackService;
    private final ObjectMapper objectMapper;
    private final Validator validator;
    private final String callbackSecret;

    public TopUpNetCallbackController(
            TopUpNetCallbackService callbackService,
            ObjectMapper objectMapper,
            Validator validator,
            @Value("${biller.topupnet.callback-secret:}") String callbackSecret
    ) {
        this.callbackService = callbackService;
        this.objectMapper = objectMapper;
        this.validator = validator;
        this.callbackSecret = callbackSecret;
    }

    @PostMapping("/topupnet")
    public ResponseEntity<TopUpNetCallbackResponse> receiveCallback(
            @RequestHeader(value = "X-Callback-Signature", required = false) String signature,
            @RequestBody byte[] body
    ) {
        if (!isValidSignature(signature, body)) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }

        TopUpNetCallbackRequest callback;
        try {
            callback = objectMapper.readValue(body, TopUpNetCallbackRequest.class);
        } catch (JacksonException ex) {
            return ResponseEntity.badRequest().build();
        }
        if (!validator.validate(callback).isEmpty()) {
            return ResponseEntity.badRequest().build();
        }

        return ResponseEntity.ok(callbackService.handleCallback(callback));
    }

    private boolean isValidSignature(String signature, byte[] body) {
        if (callbackSecret.isBlank() || signature == null || signature.isBlank()) {
            return false;
        }

        byte[] providedSignature;
        try {
            providedSignature = HexFormat.of().parseHex(signature);
        } catch (IllegalArgumentException ex) {
            return false;
        }

        try {
            Mac hmac = Mac.getInstance("HmacSHA256");
            hmac.init(new SecretKeySpec(
                    callbackSecret.getBytes(StandardCharsets.UTF_8),
                    "HmacSHA256"
            ));
            return MessageDigest.isEqual(hmac.doFinal(body), providedSignature);
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("Unable to validate TopUpNet callback signature", ex);
        }
    }
}
