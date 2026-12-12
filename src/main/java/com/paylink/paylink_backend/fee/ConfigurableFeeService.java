package com.paylink.paylink_backend.fee;

import com.paylink.paylink_backend.common.entity.FeeRule;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;

@Service
public class ConfigurableFeeService implements FeeService {

    private final FixedFeeStrategy fixedFeeStrategy;
    private final PercentageFeeStrategy percentageFeeStrategy;
    private final TieredFeeStrategy tieredFeeStrategy;

    public ConfigurableFeeService(
            FixedFeeStrategy fixedFeeStrategy,
            PercentageFeeStrategy percentageFeeStrategy,
            TieredFeeStrategy tieredFeeStrategy
    ) {
        this.fixedFeeStrategy = fixedFeeStrategy;
        this.percentageFeeStrategy = percentageFeeStrategy;
        this.tieredFeeStrategy = tieredFeeStrategy;
    }

    @Override
    public FeeBreakdown calculateFee(FeeRule feeRule, BigDecimal amount) {

        BigDecimal fee = switch (feeRule.getRuleType()) {
            case "FIXED" -> fixedFeeStrategy.calculate(feeRule, amount);
            case "PERCENTAGE" -> percentageFeeStrategy.calculate(feeRule, amount);
            case "TIERED" -> tieredFeeStrategy.calculate(feeRule, amount);
            default -> throw new IllegalArgumentException(
                    "Unsupported fee rule type: " + feeRule.getRuleType()
            );
        };

        fee = fee.setScale(2, RoundingMode.HALF_UP);

        return new FeeBreakdown(
                amount,
                fee,
                amount.add(fee)
        );
    }
}