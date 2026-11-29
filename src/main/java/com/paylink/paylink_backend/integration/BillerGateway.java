package com.paylink.paylink_backend.integration;

import java.util.UUID;

public interface BillerGateway {

    BillerPayResponse pay(BillerPayRequest request);
    BillerPayResponse checkStatus(String billerCode, Long paymentId);
}