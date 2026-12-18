package com.paylink.paylink_backend.integration;

public class UnsupportedBillerException extends RuntimeException {

    public UnsupportedBillerException(String billerCode) {
        super("Unsupported biller code: " + billerCode);
    }
}
