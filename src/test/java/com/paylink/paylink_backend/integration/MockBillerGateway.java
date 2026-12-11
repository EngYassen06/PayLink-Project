package com.paylink.paylink_backend.integration;

import org.springframework.stereotype.Service;

@Service
public class MockBillerGateway implements BillerGateway {

    @Override
    public BillerPayResponse pay(BillerPayRequest request) {
        return null;
    }

    @Override
    public BillerPayResponse queryStatus(String billerCode, String paymentReference) {
        return null;
    }
}