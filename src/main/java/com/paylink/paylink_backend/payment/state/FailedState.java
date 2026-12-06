package com.paylink.paylink_backend.payment.state;

import com.paylink.paylink_backend.common.entity.Payment;

public class FailedState implements PaymentState {
    @Override
    public String getName() { return "Failed"; }

    @Override
    public void refund(Payment payment) {
        payment.setStatus("Refunded");
    }
}
