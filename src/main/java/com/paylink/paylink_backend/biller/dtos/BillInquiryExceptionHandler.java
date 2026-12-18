package com.paylink.paylink_backend.biller.dtos;

import com.paylink.paylink_backend.biller.controllers.BillInquiryController;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.time.Instant;
import java.util.Map;

@RestControllerAdvice(assignableTypes = BillInquiryController.class)
public class BillInquiryExceptionHandler {

    @ExceptionHandler(BillInquiryException.class)
    public ResponseEntity<Map<String, Object>> handle(BillInquiryException ex) {
        return ResponseEntity.status(ex.getStatus()).body(Map.of(
                "timestamp", Instant.now().toString(),
                "status", ex.getStatus().value(),
                "error", ex.getStatus().getReasonPhrase(),
                "message", ex.getMessage()
        ));
    }
}