package com.paylink.paylink_backend.fraud.service;

import com.paylink.paylink_backend.common.entity.SystemConfig;
import com.paylink.paylink_backend.common.entity.VerificationLevel;
import com.paylink.paylink_backend.common.exception.FraudCheckException;
import com.paylink.paylink_backend.common.repository.UserRepository;
import com.paylink.paylink_backend.fraud.repository.SystemConfigRepository;
import com.paylink.paylink_backend.payment.repository.PaymentRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class DailyLimitTest {

    @Mock
    private UserRepository userRepository;

    @Mock
    private SystemConfigRepository systemConfigRepository;

    @Mock
    private PaymentRepository paymentRepository;

    @InjectMocks
    private DailyLimit dailyLimit;

    @Test
    void handle_basicUserWithinDailyLimit_passesCheck() {
        when(userRepository.findVerificationLevelByUserId(1))
                .thenReturn(Optional.of(VerificationLevel.BASIC));
        when(systemConfigRepository.findById("limit.daily.basic"))
                .thenReturn(Optional.of(config("limit.daily.basic", "5000")));
        when(paymentRepository.sumDailyPayments(eq(1), any(LocalDateTime.class)))
                .thenReturn(new BigDecimal("3000"));

        assertTrue(dailyLimit.handle(1, new BigDecimal("2000")));
    }

    @Test
    void handle_basicUserExceedsDailyLimit_throwsFraudCheckException() {
        when(userRepository.findVerificationLevelByUserId(1))
                .thenReturn(Optional.of(VerificationLevel.BASIC));
        when(systemConfigRepository.findById("limit.daily.basic"))
                .thenReturn(Optional.of(config("limit.daily.basic", "5000")));
        when(paymentRepository.sumDailyPayments(eq(1), any(LocalDateTime.class)))
                .thenReturn(new BigDecimal("4500"));

        assertThrows(FraudCheckException.class,
                () -> dailyLimit.handle(1, new BigDecimal("600")));
    }

    @Test
    void handle_verifiedUserWithinVerifiedLimit_passesCheck() {
        when(userRepository.findVerificationLevelByUserId(2))
                .thenReturn(Optional.of(VerificationLevel.VERIFIED));
        when(systemConfigRepository.findById("limit.daily.verified"))
                .thenReturn(Optional.of(config("limit.daily.verified", "50000")));
        when(paymentRepository.sumDailyPayments(eq(2), any(LocalDateTime.class)))
                .thenReturn(new BigDecimal("20000"));

        assertTrue(dailyLimit.handle(2, new BigDecimal("15000")));
    }

    @Test
    void handle_verifiedUserExceedsVerifiedLimit_throwsFraudCheckException() {
        when(userRepository.findVerificationLevelByUserId(2))
                .thenReturn(Optional.of(VerificationLevel.VERIFIED));
        when(systemConfigRepository.findById("limit.daily.verified"))
                .thenReturn(Optional.of(config("limit.daily.verified", "50000")));
        when(paymentRepository.sumDailyPayments(eq(2), any(LocalDateTime.class)))
                .thenReturn(new BigDecimal("49000"));

        assertThrows(FraudCheckException.class,
                () -> dailyLimit.handle(2, new BigDecimal("1500")));
    }

    @Test
    void handle_userNotFound_throwsIllegalStateException() {
        when(userRepository.findVerificationLevelByUserId(99))
                .thenReturn(Optional.empty());

        assertThrows(IllegalStateException.class,
                () -> dailyLimit.handle(99, new BigDecimal("100")));
    }

    private SystemConfig config(String key, String value) {
        SystemConfig sc = new SystemConfig();
        sc.setConfigKey(key);
        sc.setConfigValue(value);
        return sc;
    }
}