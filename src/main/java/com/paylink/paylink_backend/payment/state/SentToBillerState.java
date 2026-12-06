package com.paylink.paylink_backend.payment.state;

import com.paylink.paylink_backend.common.entity.Payment;

public class SentToBillerState implements PaymentState {
    @Override
    public String getName() { return "SentToBiller"; }

    @Override
    public void complete(Payment payment) {
        payment.setStatus("Completed");
    }

    @Override
    public void fail(Payment payment) {
        payment.setStatus("Failed");
    }

    @Override
    public void markUnknown(Payment payment) {
        payment.setStatus("Unknown");
    }
}
