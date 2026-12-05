package com.paylink.paylink_backend.payment.state;

public class CompletedState implements PaymentState {
    @Override
    public String getName() {
        return "Completed";
    }
}