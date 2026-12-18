package com.paylink.paylink_backend.support;

import com.paylink.paylink_backend.audit.AuditService;
import com.paylink.paylink_backend.common.entity.AccountBlock;
import com.paylink.paylink_backend.common.entity.Role;
import com.paylink.paylink_backend.common.entity.User;
import com.paylink.paylink_backend.common.repository.AccountBlockRepository;
import com.paylink.paylink_backend.common.repository.UserRepository;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.access.AccessDeniedException;

import java.time.Instant;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AccountBlockServiceTest {

    @Mock
    private AccountBlockRepository accountBlockRepository;

    @Mock
    private UserRepository userRepository;

    @Mock
    private AuditService auditService;

    @InjectMocks
    private AccountBlockService accountBlockService;

    private User buildUser(Integer id, Role role) {
        User user = new User();
        user.setUserId(id);
        user.setRole(role);
        return user;
    }

    // Test 1: Successfully block a user.
    @Test
    void blockUserSuccessfully() {

        Integer userId = 10;
        Integer actorId = 20;
        String reason = "Suspicious activity";

        when(userRepository.findById(userId)).thenReturn(Optional.of(buildUser(userId, Role.CUSTOMER)));
        when(userRepository.findById(actorId)).thenReturn(Optional.of(buildUser(actorId, Role.SUPPORT)));

        when(accountBlockRepository.findFirstActiveBlockByUserId(
                eq(userId), any(Instant.class)
        )).thenReturn(Optional.empty());

        accountBlockService.blockUser(userId, actorId, reason, null);

        ArgumentCaptor<AccountBlock> captor =
                ArgumentCaptor.forClass(AccountBlock.class);

        verify(accountBlockRepository).save(captor.capture());

        AccountBlock savedBlock = captor.getValue();

        assertEquals(userId, savedBlock.getUserId());
        assertEquals(actorId, savedBlock.getBlockedBy());
        assertEquals("MANUAL", savedBlock.getBlockType());
        assertEquals(reason, savedBlock.getReason());
        assertNull(savedBlock.getBlockedUntil());

        verify(auditService).log(
                20L, "BLOCK_ACCOUNT", "USER", "10", reason
        );
    }

    // Test 2: Reject blocking an already-blocked user.
    @Test
    void blockAlreadyBlockedUser() {

        when(userRepository.findById(10)).thenReturn(Optional.of(buildUser(10, Role.CUSTOMER)));
        when(userRepository.findById(20)).thenReturn(Optional.of(buildUser(20, Role.ADMIN)));

        when(accountBlockRepository.findFirstActiveBlockByUserId(
                eq(10), any(Instant.class)
        )).thenReturn(Optional.of(new AccountBlock()));

        assertThrows(
                IllegalStateException.class,
                () -> accountBlockService.blockUser(
                        10, 20, "Suspicious activity", null
                )
        );

        verify(accountBlockRepository, never()).save(any());
        verify(auditService, never()).log(
                any(), anyString(), anyString(), anyString(), anyString()
        );
    }

    // Test 3: Reject an expiration date in the past.
    @Test
    void rejectPastExpirationDate() {

        when(userRepository.findById(10)).thenReturn(Optional.of(buildUser(10, Role.CUSTOMER)));
        when(userRepository.findById(20)).thenReturn(Optional.of(buildUser(20, Role.ADMIN)));

        Instant pastDate = Instant.now().minusSeconds(3600);

        assertThrows(
                IllegalArgumentException.class,
                () -> accountBlockService.blockUser(
                        10, 20, "Suspicious activity", pastDate
                )
        );

        verify(accountBlockRepository, never()).save(any());
    }

    // Test 4: Reject blocking a nonexistent user.
    @Test
    void blockNonexistentUser() {

        when(userRepository.findById(10)).thenReturn(Optional.empty());

        assertThrows(
                IllegalArgumentException.class,
                () -> accountBlockService.blockUser(
                        10, 20, "Suspicious activity", null
                )
        );

        verify(accountBlockRepository, never()).save(any());
    }

    // Test 5: Reject an empty reason.
    @Test
    void rejectEmptyReason() {

        when(userRepository.findById(10)).thenReturn(Optional.of(buildUser(10, Role.CUSTOMER)));
        when(userRepository.findById(20)).thenReturn(Optional.of(buildUser(20, Role.ADMIN)));

        assertThrows(
                IllegalArgumentException.class,
                () -> accountBlockService.blockUser(10, 20, " ", null)
        );

        verify(accountBlockRepository, never()).save(any());
    }

    // Test 6: Reject blocking your own account.
    @Test
    void blockSelf_throwsIllegalArgument() {
        when(userRepository.findById(20)).thenReturn(Optional.of(buildUser(20, Role.ADMIN)));

        assertThrows(
                IllegalArgumentException.class,
                () -> accountBlockService.blockUser(20, 20, "Self block", null)
        );

        verify(accountBlockRepository, never()).save(any());
    }

    // Test 7: Reject SUPPORT user blocking an ADMIN account.
    @Test
    void supportBlockingAdmin_throwsAccessDenied() {
        when(userRepository.findById(10)).thenReturn(Optional.of(buildUser(10, Role.ADMIN)));
        when(userRepository.findById(20)).thenReturn(Optional.of(buildUser(20, Role.SUPPORT)));

        assertThrows(
                AccessDeniedException.class,
                () -> accountBlockService.blockUser(10, 20, "Attempted admin block", null)
        );

        verify(accountBlockRepository, never()).save(any());
        verify(auditService, never()).log(
                any(), anyString(), anyString(), anyString(), anyString()
        );
    }

    // Test 8: Successfully unblock a user.
    @Test
    void unblockUserSuccessfully() {

        Integer userId = 10;
        Integer actorId = 20;

        AccountBlock block = new AccountBlock();

        when(userRepository.existsById(userId)).thenReturn(true);
        when(userRepository.existsById(actorId)).thenReturn(true);

        when(accountBlockRepository.findFirstActiveBlockByUserId(
                eq(userId), any(Instant.class)
        )).thenReturn(Optional.of(block));

        accountBlockService.unblockUser(userId, actorId);

        assertNotNull(block.getUnblockedAt());
        assertEquals(actorId, block.getUnblockedBy());

        verify(accountBlockRepository).save(block);

        verify(auditService).log(
                20L, "UNBLOCK_ACCOUNT", "USER", "10",
                "Account unblocked"
        );
    }

    // Test 9: Reject unblocking a user who is not blocked.
    @Test
    void rejectUnblockingUserWhoIsNotBlocked() {

        when(userRepository.existsById(anyInt())).thenReturn(true);

        when(accountBlockRepository.findFirstActiveBlockByUserId(
                eq(10), any(Instant.class)
        )).thenReturn(Optional.empty());

        assertThrows(
                IllegalStateException.class,
                () -> accountBlockService.unblockUser(10, 20)
        );

        verify(accountBlockRepository, never()).save(any());
    }

    // Test 10: Reject unblocking a nonexistent user.
    @Test
    void unblockNonexistentUser() {

        when(userRepository.existsById(10)).thenReturn(false);

        assertThrows(
                IllegalArgumentException.class,
                () -> accountBlockService.unblockUser(10, 20)
        );

        verify(accountBlockRepository, never()).save(any());
    }
}
