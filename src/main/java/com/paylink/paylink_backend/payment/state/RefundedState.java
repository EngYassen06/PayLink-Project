package com.paylink.paylink_backend.payment.state;

public class RefundedState implements PaymentState {
    @Override
    public String getName() {
        return "Refunded";
    }
}