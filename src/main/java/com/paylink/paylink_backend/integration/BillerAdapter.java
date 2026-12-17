package com.paylink.paylink_backend.integration;

import java.math.BigDecimal;

public interface BillerAdapter {

    String getBillerCode();

    BillerInquiryResponse inquire(BillerInquiryRequest request);

    BillerPayResponse pay(BillerPayRequest request);

    BillerPayResponse queryStatus(String paymentRef);

    record BillerInquiryRequest(
            String billerCode,
            String customerReference,
            BigDecimal amount
    ) {}

    record BillerInquiryResponse(
            String billerCode,
            String billerReference,
            String customerName,
            BigDecimal amount,
            String currency,
            String status
    ) {}

    record BillerPayRequest(
            Long paymentId,
            String paymentReference,
            String billerCode,
            String customerReference,
            BigDecimal amount
    ) {}

    record BillerPayResponse(
            String status,
            String billerReference,
            String message
    ) {}
}
