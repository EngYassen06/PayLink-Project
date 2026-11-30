package com.paylink.paylink_backend.integration;

public interface BillerGateway {

    BillerPayResponse pay(BillerPayRequest request);
    BillerPayResponse checkStatus(String billerCode, Long paymentId);
}