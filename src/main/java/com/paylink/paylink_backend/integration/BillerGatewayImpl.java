package com.paylink.paylink_backend.integration;

import org.springframework.stereotype.Service;

@Service
public class BillerGatewayImpl implements BillerGateway {

    private final BillerAdapterFactory factory;

    public BillerGatewayImpl(BillerAdapterFactory factory) {
        this.factory = factory;
    }

    @Override
    public BillerAdapter.BillerInquiryResponse inquire(BillerAdapter.BillerInquiryRequest request) {
        return factory.getAdapter(request.billerCode()).inquire(request);
    }

    @Override
    public BillerAdapter.BillerPayResponse pay(BillerAdapter.BillerPayRequest request) {
        return factory.getAdapter(request.billerCode()).pay(request);
    }

    @Override
    public BillerAdapter.BillerPayResponse queryStatus(String billerCode, String paymentReference) {
        return factory.getAdapter(billerCode).queryStatus(paymentReference);
    }

    @Override
    public void validateConfiguration(String billerCode) {
        factory.getAdapter(billerCode).validateConfiguration();
    }
}
