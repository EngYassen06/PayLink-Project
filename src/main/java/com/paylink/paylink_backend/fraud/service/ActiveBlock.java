package com.paylink.paylink_backend.fraud.service;

import com.paylink.paylink_backend.common.exception.FraudCheckException;
import com.paylink.paylink_backend.common.repository.AccountBlockRepository;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.ZoneOffset;

@Service
public class ActiveBlock extends FraudCheckHandler{
    private final AccountBlockRepository accountBlockRepository;

    public ActiveBlock(AccountBlockRepository accountBlockRepository) {
        this.accountBlockRepository = accountBlockRepository;
    }

    @Override
    public boolean handle(Integer userId, BigDecimal amount) {
        boolean isBlocked = accountBlockRepository.hasActiveBlock(userId, LocalDateTime.now(ZoneOffset.UTC));
        if(isBlocked){
            throw new FraudCheckException("ACCOUNT_BLOCKED",
                    "Account is currently blocked from making payments"
            );
        }
        return handleNext(userId, amount);
    }
}
