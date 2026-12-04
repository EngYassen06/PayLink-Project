package com.paylink.paylink_backend.fraud.service;

import com.paylink.paylink_backend.common.entity.AccountBlock;
import com.paylink.paylink_backend.common.repository.AccountBlockRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.time.ZoneOffset;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class VelocityBlockRecorderTest {

    @Mock
    private AccountBlockRepository accountBlockRepository;

    @InjectMocks
    private VelocityBlockRecorder velocityBlockRecorder;

    @Test
    void recordVelocityBlock_savesVelocityBlockWithNullBlockedByAndCorrectDuration() {
        velocityBlockRecorder.recordVelocityBlock(1, 10L);

        ArgumentCaptor<AccountBlock> captor = ArgumentCaptor.forClass(AccountBlock.class);
        verify(accountBlockRepository).save(captor.capture());

        AccountBlock saved = captor.getValue();
        assertEquals(1, saved.getUserId());
        assertEquals("VELOCITY", saved.getBlockType());
        assertNull(saved.getBlockedBy());
        assertNull(saved.getUnblockedAt());

        LocalDateTime expectedMin = LocalDateTime.now(ZoneOffset.UTC).plusMinutes(9);
        assertNotNull(saved.getBlockedUntil());
        assertTrue(saved.getBlockedUntil().isAfter(expectedMin));
    }
}