package com.paylink.paylink_backend.integration;

public interface BillerGateway {

    BillerAdapter.BillerInquiryResponse inquire(BillerAdapter.BillerInquiryRequest request);
    BillerAdapter.BillerPayResponse pay(BillerAdapter.BillerPayRequest request);
    BillerAdapter.BillerPayResponse queryStatus(String billerCode, String paymentReference);
}