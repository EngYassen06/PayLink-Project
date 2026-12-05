package com.paylink.paylink_backend.payment.state;

public class PaymentStateFactory {

    public static PaymentState from(String status) {
        return switch (status) {
            case "Initiated" -> new InitiatedState();
            case "FundsHeld" -> new FundsHeldState();
            case "SentToBiller" -> new SentToBillerState();
            case "Completed" -> new CompletedState();
            case "Failed" -> new FailedState();
            case "Refunded" -> new RefundedState();
            case "Unknown" -> new UnknownState();
            case "Rejected" -> new RejectedState();
            default -> throw new IllegalArgumentException("Unknown payment status: " + status);
        };
    }
}