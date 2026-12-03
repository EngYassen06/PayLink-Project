package com.paylink.paylink_backend.common.exception;

public class NoActiveHoldException extends RuntimeException {

    public NoActiveHoldException(String message) {
        super(message);
    }
}