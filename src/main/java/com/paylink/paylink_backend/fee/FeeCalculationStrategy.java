package com.paylink.paylink_backend.fee;

import com.paylink.paylink_backend.common.entity.FeeRule;
import java.math.BigDecimal;

public interface FeeCalculationStrategy {
    BigDecimal calculate(FeeRule feeRule, BigDecimal amount);
}