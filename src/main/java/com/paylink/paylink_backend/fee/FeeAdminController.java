package com.paylink.paylink_backend.fee;

import com.paylink.paylink_backend.common.entity.FeeRule;
import com.paylink.paylink_backend.common.entity.FeeTier;
import com.paylink.paylink_backend.common.repository.FeeRuleRepository;
import com.paylink.paylink_backend.common.repository.FeeTierRepository;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/admin/fees")
public class FeeAdminController {

    private final FeeRuleRepository feeRuleRepository;
    private final FeeTierRepository feeTierRepository;

    public FeeAdminController(
            FeeRuleRepository feeRuleRepository,
            FeeTierRepository feeTierRepository) {
        this.feeRuleRepository = feeRuleRepository;
        this.feeTierRepository = feeTierRepository;
    }

    @GetMapping
    @PreAuthorize("hasRole('ADMIN')")
    public List<FeeRule> getAllFees() {
        return feeRuleRepository.findAll();
    }

    @PutMapping
    @PreAuthorize("hasRole('ADMIN')")
    @Transactional
    public FeeRule updateFee(@RequestBody FeeUpdateRequest request) {

        FeeRule feeRule = feeRuleRepository.findById(request.id())
                .orElseThrow(() -> new IllegalArgumentException("Fee rule not found"));

        switch (feeRule.getRuleType()) {

            case "FIXED" -> {
                if (request.fixedAmount() == null
                        || request.fixedAmount().compareTo(java.math.BigDecimal.ZERO) < 0) {
                    throw new IllegalArgumentException("Fixed amount must be zero or greater");
                }

                feeRule.setFixedAmount(request.fixedAmount());
            }

            case "PERCENTAGE" -> {
                if (request.percentageRate() == null || request.minFee() == null
                        || request.percentageRate().compareTo(java.math.BigDecimal.ZERO) < 0
                        || request.minFee().compareTo(java.math.BigDecimal.ZERO) < 0) {
                    throw new IllegalArgumentException(
                            "Percentage rate and minimum fee must be zero or greater");
                }

                feeRule.setPercentageRate(request.percentageRate());
                feeRule.setMinFee(request.minFee());
            }

            case "TIERED" -> {
                if (request.tiers() == null || request.tiers().isEmpty()) {
                    throw new IllegalArgumentException("At least one fee tier is required");
                }

                if (request.tiers().get(request.tiers().size() - 1).upperBound() != null) {
                    throw new IllegalArgumentException(
                            "The final tier must have a null upper bound");
                }

                for (FeeUpdateRequest.TierRequest tierRequest : request.tiers()) {
                    if (tierRequest.feeAmount() == null
                            || tierRequest.feeAmount().compareTo(java.math.BigDecimal.ZERO) < 0) {
                        throw new IllegalArgumentException("Tier fee must be zero or greater");
                    }

                    if (tierRequest.upperBound() != null
                            && tierRequest.upperBound().compareTo(java.math.BigDecimal.ZERO) <= 0) {
                        throw new IllegalArgumentException(
                                "Tier upper bound must be greater than zero");
                    }
                }

                feeTierRepository.deleteByFeeRule_Id(feeRule.getId());

                for (FeeUpdateRequest.TierRequest tierRequest : request.tiers()) {
                    FeeTier tier = new FeeTier();
                    tier.setFeeRule(feeRule);
                    tier.setUpperBound(tierRequest.upperBound());
                    tier.setFeeAmount(tierRequest.feeAmount());

                    feeTierRepository.save(tier);
                }
            }

            default -> throw new IllegalStateException(
                    "Unknown fee rule type: " + feeRule.getRuleType());
        }

        return feeRuleRepository.save(feeRule);
    }
}