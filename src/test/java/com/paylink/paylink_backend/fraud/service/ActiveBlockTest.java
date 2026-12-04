package com.paylink.paylink_backend.fraud.service;

import com.paylink.paylink_backend.common.exception.FraudCheckException;
import com.paylink.paylink_backend.common.repository.AccountBlockRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ActiveBlockTest {

    @Mock
    private AccountBlockRepository accountBlockRepository;

    @InjectMocks
    private ActiveBlock activeBlock;

    @Test
    void handle_whenNoActiveBlock_passesCheck() {
        when(accountBlockRepository.hasActiveBlock(eq(1), any(LocalDateTime.class)))
                .thenReturn(false);

        assertTrue(activeBlock.handle(1, new BigDecimal("100.00")));
    }

    @Test
    void handle_whenActiveBlockExists_throwsFraudCheckException() {
        when(accountBlockRepository.hasActiveBlock(eq(1), any(LocalDateTime.class)))
                .thenReturn(true);

        assertThrows(FraudCheckException.class,
                () -> activeBlock.handle(1, new BigDecimal("100.00")));
    }
}