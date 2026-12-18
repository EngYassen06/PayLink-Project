package com.paylink.paylink_backend.biller.dtos;

import org.springframework.http.HttpStatus;

public class BillInquiryException extends RuntimeException {

    private final HttpStatus status;

    public BillInquiryException(HttpStatus status, String message) {
        super(message);
        this.status = status;
    }

    public HttpStatus getStatus() {
        return status;
    }
}