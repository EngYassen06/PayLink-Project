package com.paylink.paylink_backend.common.exception;

public class FraudCheckException extends RuntimeException {

    private final String reasonCode;

    public FraudCheckException(String reasonCode, String message) {
        super(message);
        this.reasonCode = reasonCode;
    }

    public String getReasonCode() {
        return reasonCode;
    }
}