package com.paylink.paylink_backend.fraud.service;

import org.springframework.stereotype.Service;

import java.math.BigDecimal;

public abstract class FraudCheckHandler {
    private FraudCheckHandler next;

    public FraudCheckHandler setNext(FraudCheckHandler next) {
        this.next = next;
        return next;
    }

    public abstract boolean handle(Integer userId , BigDecimal amount);

    protected boolean handleNext(Integer userId , BigDecimal amount) {
        if (next == null) {
            return true;
        }
        return next.handle(userId, amount);
    }
}
