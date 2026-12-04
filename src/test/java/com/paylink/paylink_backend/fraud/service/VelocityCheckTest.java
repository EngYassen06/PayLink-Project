package com.paylink.paylink_backend.fraud.service;

import com.paylink.paylink_backend.common.entity.SystemConfig;
import com.paylink.paylink_backend.common.exception.FraudCheckException;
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
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class VelocityCheckTest {

    @Mock
    private PaymentRepository paymentRepository;

    @Mock
    private SystemConfigRepository systemConfigRepository;

    @Mock
    private VelocityBlockRecorder velocityBlockRecorder;

    @InjectMocks
    private VelocityCheck velocityCheck;

    @Test
    void handle_belowVelocityThreshold_passesWithoutBlocking() {
        when(systemConfigRepository.findById("velocity.window_seconds"))
                .thenReturn(Optional.of(config("velocity.window_seconds", "60")));
        when(systemConfigRepository.findById("velocity.max_payments"))
                .thenReturn(Optional.of(config("velocity.max_payments", "3")));
        when(paymentRepository.countByCustomerIdAndCreatedAtGreaterThanEqual(eq(1), any(LocalDateTime.class)))
                .thenReturn(2L);

        assertTrue(velocityCheck.handle(1, new BigDecimal("100")));
        verifyNoInteractions(velocityBlockRecorder);
    }

    @Test
    void handle_reachesVelocityThreshold_recordsBlockAndThrowsException() {
        when(systemConfigRepository.findById("velocity.window_seconds"))
                .thenReturn(Optional.of(config("velocity.window_seconds", "60")));
        when(systemConfigRepository.findById("velocity.max_payments"))
                .thenReturn(Optional.of(config("velocity.max_payments", "3")));
        when(systemConfigRepository.findById("velocity.block_minutes"))
                .thenReturn(Optional.of(config("velocity.block_minutes", "10")));
        when(paymentRepository.countByCustomerIdAndCreatedAtGreaterThanEqual(eq(1), any(LocalDateTime.class)))
                .thenReturn(3L);

        assertThrows(FraudCheckException.class,
                () -> velocityCheck.handle(1, new BigDecimal("100")));

        verify(velocityBlockRecorder, times(1)).recordVelocityBlock(1, 10L);
    }

    private SystemConfig config(String key, String value) {
        SystemConfig sc = new SystemConfig();
        sc.setConfigKey(key);
        sc.setConfigValue(value);
        return sc;
    }
}