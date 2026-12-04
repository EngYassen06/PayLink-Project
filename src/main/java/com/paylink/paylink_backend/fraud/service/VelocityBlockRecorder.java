package com.paylink.paylink_backend.fraud.service;

import com.paylink.paylink_backend.common.entity.AccountBlock;
import com.paylink.paylink_backend.common.repository.AccountBlockRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.ZoneOffset;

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
        block.setBlockedUntil(LocalDateTime.now(ZoneOffset.UTC).plusMinutes(blockMinutes));

        accountBlockRepository.save(block);
    }
}