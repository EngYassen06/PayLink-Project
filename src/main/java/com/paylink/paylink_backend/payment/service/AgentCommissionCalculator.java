package com.paylink.paylink_backend.payment.service;

import com.paylink.paylink_backend.common.entity.Payment;
import com.paylink.paylink_backend.common.repository.SystemConfigRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;

@Slf4j
@Component
@RequiredArgsConstructor
public class AgentCommissionCalculator {

    private static final String COMMISSION_RATE_CONFIG_KEY = "commission.agent_rate";
    private static final BigDecimal DEFAULT_AGENT_COMMISSION_RATE = new BigDecimal("0.40");

    private final SystemConfigRepository systemConfigRepository;

    public void applyCommission(Payment payment) {
        if (payment.getAgent() == null) {
            return;
        }
        BigDecimal commissionRate = resolveAgentCommissionRate();
        BigDecimal commissionAmount = payment.getFeeAmount()
                .multiply(commissionRate)
                .setScale(4, RoundingMode.HALF_UP);
        payment.setCommissionRate(commissionRate);
        payment.setCommissionAmount(commissionAmount);
    }

    public BigDecimal resolveAgentCommissionRate() {
        return systemConfigRepository.findById(COMMISSION_RATE_CONFIG_KEY)
                .map(cfg -> {
                    try {
                        BigDecimal val = new BigDecimal(cfg.getConfigValue().trim());
                        return (val.compareTo(BigDecimal.ZERO) > 0 && val.compareTo(BigDecimal.ONE) <= 0)
                                ? val
                                : DEFAULT_AGENT_COMMISSION_RATE;
                    } catch (Exception ex) {
                        log.warn("Invalid {} config '{}', using default {}",
                                COMMISSION_RATE_CONFIG_KEY, cfg.getConfigValue(), DEFAULT_AGENT_COMMISSION_RATE);
                        return DEFAULT_AGENT_COMMISSION_RATE;
                    }
                })
                .orElse(DEFAULT_AGENT_COMMISSION_RATE);
    }
}
