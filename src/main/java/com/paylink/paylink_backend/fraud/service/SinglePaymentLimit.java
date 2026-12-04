package com.paylink.paylink_backend.fraud.service;

import com.paylink.paylink_backend.common.entity.SystemConfig;
import com.paylink.paylink_backend.common.exception.FraudCheckException;
import com.paylink.paylink_backend.fraud.repository.SystemConfigRepository;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;

@Service
public class SinglePaymentLimit extends FraudCheckHandler {
    private final SystemConfigRepository systemConfigRepository;

    public SinglePaymentLimit(SystemConfigRepository systemConfigRepository) {
        this.systemConfigRepository = systemConfigRepository;
    }

    @Override
    public boolean handle(Integer userId, BigDecimal amount) {
        SystemConfig systemConfigMin = systemConfigRepository
                .findById("payment.global_min_amount")
                .orElseThrow(() -> new IllegalStateException("Missing config key: payment.global_min_amount"));
        SystemConfig systemConfigMax = systemConfigRepository
                .findById("payment.global_max_amount")
                .orElseThrow(() -> new IllegalStateException("Missing config key: payment.global_max_amount"));

        BigDecimal minAmount = new BigDecimal(systemConfigMin.getConfigValue());
        BigDecimal maxAmount = new BigDecimal(systemConfigMax.getConfigValue());

        if (amount.compareTo(minAmount) < 0) {
            throw new FraudCheckException(
                    "BELOW_MIN_AMOUNT",
                    "Payment amount is below the minimum allowed limit of " + minAmount
            );
        }
        if (amount.compareTo(maxAmount) > 0) {
            throw new FraudCheckException(
                    "EXCEEDS_MAX_AMOUNT",
                    "Payment amount exceeds the maximum allowed limit of " + maxAmount
            );
        }

        return handleNext(userId, amount);
    }
}