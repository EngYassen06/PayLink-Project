package com.paylink.paylink_backend.payment;

import com.paylink.paylink_backend.common.entity.Payment;
import com.paylink.paylink_backend.payment.state.PaymentStateFactory;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class PaymentStateTest {

    @Test
    void validTransitions_happyPath_succeed() {
        Payment payment = new Payment();
        payment.setStatus("Initiated");

        PaymentStateFactory.from(payment.getStatus()).holdFunds(payment);
        assertEquals("FundsHeld", payment.getStatus());

        PaymentStateFactory.from(payment.getStatus()).sendToBiller(payment);
        assertEquals("SentToBiller", payment.getStatus());

        PaymentStateFactory.from(payment.getStatus()).complete(payment);
        assertEquals("Completed", payment.getStatus());
    }

    @Test
    void invalidTransition_fromCompleted_throwsIllegalStateException() {
        Payment payment = new Payment();
        payment.setStatus("Completed");

        assertThrows(IllegalStateException.class,
                () -> PaymentStateFactory.from(payment.getStatus()).holdFunds(payment));
        assertThrows(IllegalStateException.class,
                () -> PaymentStateFactory.from(payment.getStatus()).fail(payment));
    }

    @Test
    void invalidTransition_skippingFundsHeld_throwsIllegalStateException() {
        Payment payment = new Payment();
        payment.setStatus("Initiated");

        assertThrows(IllegalStateException.class,
                () -> PaymentStateFactory.from(payment.getStatus()).sendToBiller(payment));
    }

    @Test
    void unknownStatus_throwsIllegalArgumentException() {
        assertThrows(IllegalArgumentException.class,
                () -> PaymentStateFactory.from("NonExistentStatus"));
    }
}