package com.paylink.paylink_backend.fee;

import com.paylink.paylink_backend.audit.AuditService;
import com.paylink.paylink_backend.common.entity.FeeRule;
import com.paylink.paylink_backend.common.entity.FeeTier;
import com.paylink.paylink_backend.common.entity.User;
import com.paylink.paylink_backend.common.repository.FeeRuleRepository;
import com.paylink.paylink_backend.common.repository.FeeTierRepository;
import com.paylink.paylink_backend.common.repository.UserRepository;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.util.List;

@RestController
@RequestMapping("/api/admin/fees")
public class FeeAdminController {

    private final FeeRuleRepository feeRuleRepository;
    private final FeeTierRepository feeTierRepository;
    private final UserRepository userRepository;
    private final AuditService auditService;

    public FeeAdminController(
            FeeRuleRepository feeRuleRepository,
            FeeTierRepository feeTierRepository,
            UserRepository userRepository,
            AuditService auditService) {
        this.feeRuleRepository = feeRuleRepository;
        this.feeTierRepository = feeTierRepository;
        this.userRepository = userRepository;
        this.auditService = auditService;
    }

    @GetMapping
    @PreAuthorize("hasRole('ADMIN')")
    public List<FeeRule> getAllFees() {
        return feeRuleRepository.findAll();
    }

    @PutMapping
    @PreAuthorize("hasRole('ADMIN')")
    @Transactional
    public FeeRule updateFee(@Valid @RequestBody FeeUpdateRequest request) {
        Long actorUserId = resolveActorUserId();

        FeeRule feeRule = feeRuleRepository.findById(request.id())
                .orElseThrow(() -> new IllegalArgumentException("Fee rule not found"));

        String oldValue = formatFeeSnapshot(feeRule);

        switch (feeRule.getRuleType()) {

            case "FIXED" -> {
                if (request.fixedAmount() == null
                        || request.fixedAmount().compareTo(BigDecimal.ZERO) < 0) {
                    throw new IllegalArgumentException("Fixed amount must be zero or greater");
                }

                feeRule.setFixedAmount(request.fixedAmount());
            }

            case "PERCENTAGE" -> {
                if (request.percentageRate() == null || request.minFee() == null
                        || request.percentageRate().compareTo(BigDecimal.ZERO) < 0
                        || request.minFee().compareTo(BigDecimal.ZERO) < 0) {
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
                            || tierRequest.feeAmount().compareTo(BigDecimal.ZERO) < 0) {
                        throw new IllegalArgumentException("Tier fee must be zero or greater");
                    }

                    if (tierRequest.upperBound() != null
                            && tierRequest.upperBound().compareTo(BigDecimal.ZERO) <= 0) {
                        throw new IllegalArgumentException(
                                "Tier upper bound must be greater than zero");
                    }
                }

                feeTierRepository.deleteByFeeRule_Id(feeRule.getId());
                feeTierRepository.flush();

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

        FeeRule saved = feeRuleRepository.save(feeRule);
        String newValue = "TIERED".equals(saved.getRuleType())
                ? "ruleType=TIERED, tiers=" + request.tiers().size()
                : formatFeeSnapshot(saved);

        String entityId = saved.getId() != null ? String.valueOf(saved.getId()) : "UNKNOWN";
        String auditReason = (request.reason() != null && !request.reason().isBlank())
                ? request.reason().trim()
                : "Updated " + saved.getRuleType() + " fee rule " + entityId;

        auditService.log(
                actorUserId,
                "FEE_RULE_UPDATED",
                "FEE_RULE",
                entityId,
                auditReason,
                oldValue,
                newValue
        );

        return saved;
    }

    private String formatFeeSnapshot(FeeRule rule) {
        return switch (rule.getRuleType()) {
            case "FIXED" -> "ruleType=FIXED, fixedAmount=" + rule.getFixedAmount();
            case "PERCENTAGE" -> "ruleType=PERCENTAGE, percentageRate=" + rule.getPercentageRate()
                    + ", minFee=" + rule.getMinFee();
            case "TIERED" -> "ruleType=TIERED";
            default -> "ruleType=" + rule.getRuleType();
        };
    }

    private Long resolveActorUserId() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || authentication.getName() == null
                || authentication.getName().isBlank()) {
            throw new ResponseStatusException(
                    HttpStatus.UNAUTHORIZED, "Authenticated admin user not found");
        }
        return userRepository.findByEmail(authentication.getName())
                .map(User::getUserId)
                .map(Integer::longValue)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.UNAUTHORIZED, "Authenticated admin user not found"));
    }
}