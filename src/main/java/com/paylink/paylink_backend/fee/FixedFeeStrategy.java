package com.paylink.paylink_backend.fee;

import com.paylink.paylink_backend.common.entity.FeeRule;

import java.math.BigDecimal;

import org.springframework.stereotype.Component;

@Component
public class FixedFeeStrategy implements FeeCalculationStrategy {

    @Override
    public BigDecimal calculate(FeeRule feeRule, BigDecimal amount) {
        return feeRule.getFixedAmount();
    }
}