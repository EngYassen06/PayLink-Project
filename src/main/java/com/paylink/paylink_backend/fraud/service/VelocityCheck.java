package com.paylink.paylink_backend.fraud.service;


import com.paylink.paylink_backend.common.entity.AccountBlock;
import com.paylink.paylink_backend.common.entity.SystemConfig;
import com.paylink.paylink_backend.common.exception.FraudCheckException;
import com.paylink.paylink_backend.common.repository.AccountBlockRepository;
import com.paylink.paylink_backend.fraud.repository.SystemConfigRepository;
import com.paylink.paylink_backend.payment.repository.PaymentRepository;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.ZoneOffset;

@Service
public class VelocityCheck extends FraudCheckHandler {
    private final PaymentRepository paymentRepository;
    private final SystemConfigRepository systemConfigRepository;
    private final AccountBlockRepository accountBlockRepository;
    private final VelocityBlockRecorder velocityBlockRecorder;

    public VelocityCheck(PaymentRepository paymentRepository,
                         SystemConfigRepository systemConfigRepository,
                         AccountBlockRepository accountBlockRepository,
                         VelocityBlockRecorder velocityBlockRecorder) {
        this.paymentRepository = paymentRepository;
        this.systemConfigRepository = systemConfigRepository;
        this.accountBlockRepository = accountBlockRepository;
        this.velocityBlockRecorder = velocityBlockRecorder;
    }

    @Override
    public boolean handle(Integer userId, BigDecimal amount) {
        SystemConfig windowConfig = systemConfigRepository
                .findById("velocity.window_seconds")
                .orElseThrow(() -> new IllegalStateException("Missing config key: velocity.window_seconds"));

        SystemConfig maxPaymentsConfig = systemConfigRepository
                .findById("velocity.max_payments")
                .orElseThrow(() -> new IllegalStateException("Missing config key: velocity.max_payments"));

        long windowSeconds = Long.parseLong(windowConfig.getConfigValue());
        long maxPayments = Long.parseLong(maxPaymentsConfig.getConfigValue());

        LocalDateTime since = LocalDateTime.now(ZoneOffset.UTC).minusSeconds(windowSeconds);
        long recentCount = paymentRepository.countByCustomerIdAndCreatedAtGreaterThanEqual(userId, since);

        if (recentCount >= maxPayments) {
            SystemConfig blockMinutesConfig = systemConfigRepository
                    .findById("velocity.block_minutes")
                    .orElseThrow(() -> new IllegalStateException("Missing config key: velocity.block_minutes"));

            long blockMinutes = Long.parseLong(blockMinutesConfig.getConfigValue());
            velocityBlockRecorder.recordVelocityBlock(userId, blockMinutes);

            throw new FraudCheckException(
                    "VELOCITY_LIMIT_EXCEEDED",
                    "Too many payment attempts (" + maxPayments + " in " + windowSeconds
                            + "s). Account temporarily blocked for " + blockMinutes + " minutes."
            );
        }
        return handleNext(userId, amount);
    }
}
