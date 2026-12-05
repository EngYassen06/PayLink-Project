package com.paylink.paylink_backend.payment.state;

import com.paylink.paylink_backend.common.entity.Payment;

public interface PaymentState {

    String getName();

    default void holdFunds(Payment payment) {
        throw invalidTransition("FundsHeld");
    }

    default void reject(Payment payment) {
        throw invalidTransition("Rejected");
    }

    default void sendToBiller(Payment payment) {
        throw invalidTransition("SentToBiller");
    }

    default void complete(Payment payment) {
        throw invalidTransition("Completed");
    }

    default void fail(Payment payment) {
        throw invalidTransition("Failed");
    }

    default void markUnknown(Payment payment) {
        throw invalidTransition("Unknown");
    }

    default void refund(Payment payment) {
        throw invalidTransition("Refunded");
    }

    private IllegalStateException invalidTransition(String target) {
        return new IllegalStateException(
                "Invalid payment transition from " + getName() + " to " + target
        );
    }
}