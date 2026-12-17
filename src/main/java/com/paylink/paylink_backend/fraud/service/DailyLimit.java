package com.paylink.paylink_backend.fraud.service;

import com.paylink.paylink_backend.common.entity.SystemConfig;
import com.paylink.paylink_backend.common.entity.VerificationLevel;
import com.paylink.paylink_backend.common.exception.FraudCheckException;
import com.paylink.paylink_backend.common.repository.UserRepository;
import com.paylink.paylink_backend.fraud.repository.SystemConfigRepository;
import com.paylink.paylink_backend.payment.repository.PaymentRepository;
import org.springframework.stereotype.Service;

import java.time.ZoneId;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;

@Service
public class DailyLimit extends FraudCheckHandler {
    private static final ZoneId CAIRO_ZONE = ZoneId.of("Africa/Cairo");

    private final UserRepository userRepository;
    private final SystemConfigRepository systemConfigRepository;
    private final PaymentRepository paymentRepository;

    public DailyLimit(UserRepository userRepository,
                      SystemConfigRepository systemConfigRepository,
                      PaymentRepository paymentRepository) {
        this.userRepository = userRepository;
        this.systemConfigRepository = systemConfigRepository;
        this.paymentRepository = paymentRepository;
    }

    @Override
    public boolean handle(Integer userId, BigDecimal amount) {
        VerificationLevel verificationLevel = userRepository.findVerificationLevelByUserId(userId)
                .orElseThrow(() -> new IllegalStateException("User not found"));

        String configKey = (verificationLevel == VerificationLevel.VERIFIED) ? "limit.daily.verified" : "limit.daily.basic";

        SystemConfig systemConfig = systemConfigRepository
                .findById(configKey)
                .orElseThrow(() -> new IllegalStateException("Missing config key: " + configKey));

        BigDecimal limit = new BigDecimal(systemConfig.getConfigValue());
        LocalDateTime startOfDay = LocalDate.now(CAIRO_ZONE)
                .atStartOfDay(CAIRO_ZONE)
                .withZoneSameInstant(ZoneOffset.UTC)
                .toLocalDateTime();
        BigDecimal spentToday = paymentRepository.sumDailyPayments(userId, startOfDay);

        if (spentToday.add(amount).compareTo(limit) > 0) {
            throw new FraudCheckException(
                    "DAILY_LIMIT_EXCEEDED",
                    "Payment exceeds the daily limit of " + limit
            );
        }

        return handleNext(userId, amount);
    }
}