package com.paylink.paylink_backend.fee;

import com.paylink.paylink_backend.common.entity.FeeRule;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;

@Component
public class PercentageFeeStrategy implements FeeCalculationStrategy {

    @Override
    public BigDecimal calculate(FeeRule feeRule, BigDecimal amount) {
        BigDecimal fee = amount.multiply(feeRule.getPercentageRate());

        return fee.max(feeRule.getMinFee());
    }
}