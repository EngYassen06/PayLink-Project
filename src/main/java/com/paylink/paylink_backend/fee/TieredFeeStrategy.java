package com.paylink.paylink_backend.fee;

import com.paylink.paylink_backend.common.entity.FeeRule;
import com.paylink.paylink_backend.common.entity.FeeTier;
import com.paylink.paylink_backend.common.repository.FeeTierRepository;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.Comparator;
import java.util.List;

@Component
public class TieredFeeStrategy implements FeeCalculationStrategy {

    private final FeeTierRepository feeTierRepository;

    public TieredFeeStrategy(FeeTierRepository feeTierRepository) {
        this.feeTierRepository = feeTierRepository;
    }

    @Override
    public BigDecimal calculate(FeeRule feeRule, BigDecimal amount) {
        List<FeeTier> tiers = feeTierRepository.findByFeeRule_Id(feeRule.getId());

        return tiers.stream()
                .sorted(Comparator.comparing(
                        FeeTier::getUpperBound,
                        Comparator.nullsLast(Comparator.naturalOrder())
                ))
                .filter(tier ->
                        tier.getUpperBound() == null ||
                                amount.compareTo(tier.getUpperBound()) <= 0
                )
                .map(FeeTier::getFeeAmount)
                .findFirst()
                .orElseThrow(() ->
                        new IllegalArgumentException("No matching fee tier found for this amount"));
    }
}