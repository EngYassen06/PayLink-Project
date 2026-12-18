package com.paylink.paylink_backend.integration;

import java.math.BigDecimal;

public interface BillerAdapter {

    String getBillerCode();

    BillerInquiryResponse inquire(BillerInquiryRequest request);

    BillerPayResponse pay(BillerPayRequest request);

    BillerPayResponse queryStatus(String paymentRef);

    /**
     * Fails fast when this adapter cannot dispatch payments because its configuration is
     * incomplete. Called before any funds are held, so a misconfigured biller rejects the
     * request instead of leaving a held payment that can never be dispatched.
     */
    default void validateConfiguration() {
    }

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
            BigDecimal amount,
            String currency
    ) {
        public BillerPayRequest(
                Long paymentId,
                String paymentReference,
                String billerCode,
                String customerReference,
                BigDecimal amount
        ) {
            this(paymentId, paymentReference, billerCode, customerReference, amount, null);
        }
    }

    record BillerPayResponse(
            String status,
            String billerReference,
            String message,
            String customerReference,
            BigDecimal amount,
            String currency
    ) {
        public BillerPayResponse(String status, String billerReference, String message) {
            this(status, billerReference, message, null, null, null);
        }
    }

    static BillerPayResponse verifyTerminalResponse(
            BillerPayResponse response,
            String expectedReference,
            BigDecimal expectedAmount,
            String expectedCustomerReference,
            String expectedCurrency
    ) {
        if (response == null
                || (!"SUCCESS".equals(response.status()) && !"FAILED".equals(response.status()))) {
            return response;
        }

        boolean matches = response.billerReference() != null
                && !response.billerReference().isBlank()
                && response.amount() != null
                && response.customerReference() != null
                && !response.customerReference().isBlank()
                && response.currency() != null
                && !response.currency().isBlank()
                && (expectedReference == null || expectedReference.equals(response.billerReference()))
                && (expectedAmount == null || expectedAmount.compareTo(response.amount()) == 0)
                && (expectedCustomerReference == null
                    || expectedCustomerReference.equals(response.customerReference()))
                && (expectedCurrency == null || expectedCurrency.equals(response.currency()));
        if (matches) {
            return response;
        }
        return new BillerPayResponse(
                "UNKNOWN",
                response.billerReference(),
                response.message(),
                response.customerReference(),
                response.amount(),
                response.currency()
        );
    }
}
