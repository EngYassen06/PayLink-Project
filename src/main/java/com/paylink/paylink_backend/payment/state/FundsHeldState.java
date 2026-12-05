package com.paylink.paylink_backend.payment.state;

import com.paylink.paylink_backend.common.entity.Payment;

public class FundsHeldState implements PaymentState {
    @Override
    public String getName() { return "FundsHeld"; }

    @Override
    public void sendToBiller(Payment payment) {
        payment.setStatus("SentToBiller");
    }
}