package com.paylink.paylink_backend.payment.state;

import com.paylink.paylink_backend.common.entity.Payment;

public class UnknownState implements PaymentState {
    @Override
    public String getName() { return "Unknown"; }

    @Override
    public void complete(Payment payment) {
        payment.setStatus("Completed");
    }

    @Override
    public void fail(Payment payment) {
        payment.setStatus("Failed");
    }
}