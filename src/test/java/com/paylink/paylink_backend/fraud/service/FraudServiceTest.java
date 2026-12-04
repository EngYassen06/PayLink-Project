package com.paylink.paylink_backend.fraud.service;

import com.paylink.paylink_backend.common.exception.FraudCheckException;
import com.paylink.paylink_backend.common.repository.WalletRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class FraudServiceTest {

    @Mock
    private ActiveBlock activeBlock;

    @Mock
    private SinglePaymentLimit singlePaymentLimit;

    @Mock
    private DailyLimit dailyLimit;

    @Mock
    private VelocityCheck velocityCheck;

    @Mock
    private WalletRepository walletRepository;

    @Test
    void validatePayment_whenActiveBlockFails_shortCircuitsChain() {
        when(activeBlock.setNext(singlePaymentLimit)).thenReturn(singlePaymentLimit);
        when(singlePaymentLimit.setNext(dailyLimit)).thenReturn(dailyLimit);
        when(dailyLimit.setNext(velocityCheck)).thenReturn(velocityCheck);

        when(activeBlock.handle(1, new BigDecimal("200")))
                .thenThrow(new FraudCheckException("ACCOUNT_BLOCKED", "Blocked"));

        FraudService fraudService = new FraudService(
                activeBlock, singlePaymentLimit, dailyLimit, velocityCheck, walletRepository
        );

        assertThrows(FraudCheckException.class,
                () -> fraudService.validatePayment(1, new BigDecimal("200")));

        InOrder inOrder = inOrder(walletRepository, activeBlock);
        inOrder.verify(walletRepository).findByUserIdForUpdate(1);
        inOrder.verify(activeBlock).handle(1, new BigDecimal("200"));

        verify(singlePaymentLimit, never()).handle(any(), any());
        verify(dailyLimit, never()).handle(any(), any());
        verify(velocityCheck, never()).handle(any(), any());
    }
}