package com.paylink.paylink_backend.fraud.service;

import com.paylink.paylink_backend.common.entity.AccountBlock;
import com.paylink.paylink_backend.common.repository.AccountBlockRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.temporal.ChronoUnit;

@Service
public class VelocityBlockRecorder {
    private final AccountBlockRepository accountBlockRepository;

    public VelocityBlockRecorder(AccountBlockRepository accountBlockRepository) {
        this.accountBlockRepository = accountBlockRepository;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void recordVelocityBlock(Integer userId, long blockMinutes) {
        AccountBlock block = new AccountBlock();
        block.setUserId(userId);
        block.setBlockType("VELOCITY");
        block.setReason("Exceeded max payments in velocity window");
        block.setBlockedUntil(Instant.now().plus(blockMinutes, ChronoUnit.MINUTES));

        accountBlockRepository.save(block);
    }
}