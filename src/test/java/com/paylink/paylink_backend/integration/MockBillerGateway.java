package com.paylink.paylink_backend.integration;

public class MockBillerGateway implements BillerGateway {

    @Override
    public BillerAdapter.BillerInquiryResponse inquire(BillerAdapter.BillerInquiryRequest request) {
        return null;
    }

    @Override
    public BillerAdapter.BillerPayResponse pay(BillerAdapter.BillerPayRequest request) {
        return null;
    }

    @Override
    public BillerAdapter.BillerPayResponse queryStatus(String billerCode, String paymentReference) {
        return null;
    }
}