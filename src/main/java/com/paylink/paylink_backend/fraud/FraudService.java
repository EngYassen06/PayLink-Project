package com.paylink.paylink_backend.fraud;

import com.paylink.paylink_backend.common.exception.FraudCheckException;
import com.paylink.paylink_backend.common.repository.WalletRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;

@Service
public class FraudService {
    private final FraudCheckHandler chainHead;
    private final WalletRepository walletRepository;

    public FraudService(
            ActiveBlock activeBlock,
            SinglePaymentLimit singlePaymentLimit,
            DailyLimit dailyLimit,
            VelocityCheck velocityCheck,
            WalletRepository walletRepository
    ) {
        activeBlock.setNext(singlePaymentLimit).setNext(dailyLimit).setNext(velocityCheck);
        this.chainHead = activeBlock;
        this.walletRepository = walletRepository;
    }

    @Transactional(noRollbackFor = FraudCheckException.class)
    public void validatePayment(Integer userId, BigDecimal amount) {
        walletRepository.findByUserIdForUpdate(userId);
        chainHead.handle(userId, amount);
    }
}