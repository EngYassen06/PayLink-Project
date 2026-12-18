package com.paylink.paylink_backend.integration;

public interface BillerGateway {

    BillerAdapter.BillerInquiryResponse inquire(BillerAdapter.BillerInquiryRequest request);
    BillerAdapter.BillerPayResponse pay(BillerAdapter.BillerPayRequest request);
    BillerAdapter.BillerPayResponse queryStatus(String billerCode, String paymentReference);

    /**
     * Verifies that the adapter for this biller is configured well enough to dispatch a payment.
     * Implementations throw when the biller cannot be reached because configuration is missing.
     */
    default void validateConfiguration(String billerCode) {
    }
}