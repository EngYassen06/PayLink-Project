package com.paylink.paylink_backend.wallet;

public interface PaymentReferenceResolver {

    PaymentRefInfo resolveByReference(String paymentRef);
}