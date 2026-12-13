package com.paylink.paylink_backend.integration;

public interface BillerGateway {

    BillerPayResponse pay(BillerPayRequest request);
    BillerPayResponse queryStatus(String billerCode, String paymentReference);
}