package com.paylink.paylink_backend.payment.state;

public class RejectedState implements PaymentState {
    @Override
    public String getName() {
        return "Rejected";
    }
}