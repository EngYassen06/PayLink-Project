package com.paylink.paylink_backend.payment.state;

import com.paylink.paylink_backend.common.entity.Payment;

public class InitiatedState implements PaymentState {
    @Override
    public String getName() { return "Initiated"; }

    @Override
    public void holdFunds(Payment payment) {
        payment.setStatus("FundsHeld");
    }

    @Override
    public void reject(Payment payment) {
        payment.setStatus("Rejected");
    }
}