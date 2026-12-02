package com.paylink.paylink_backend.fraud.service;

import com.paylink.paylink_backend.fraud.service.*;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;

@Service
public class FraudService {
    private final FraudCheckHandler chainHead;

    public FraudService(ActiveBlock activeBlock, SinglePaymentLimit singlePaymentLimit, DailyLimit dailyLimit, VelocityCheck velocityCheck) {
        activeBlock.setNext(singlePaymentLimit).setNext(dailyLimit).setNext(velocityCheck);
        this.chainHead = activeBlock;
    }

    public void validatePayment(Integer userId, BigDecimal amount) {
        chainHead.handle(userId, amount);
    }
}