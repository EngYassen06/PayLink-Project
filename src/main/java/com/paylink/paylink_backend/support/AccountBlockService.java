package com.paylink.paylink_backend.support;

import com.paylink.paylink_backend.audit.AuditService;
import com.paylink.paylink_backend.common.entity.AccountBlock;
import com.paylink.paylink_backend.common.entity.Role;
import com.paylink.paylink_backend.common.entity.User;
import com.paylink.paylink_backend.common.repository.AccountBlockRepository;
import com.paylink.paylink_backend.common.repository.UserRepository;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

@Service
public class AccountBlockService {

    private final AccountBlockRepository accountBlockRepository;
    private final UserRepository userRepository;
    private final AuditService auditService;

    public AccountBlockService(
            AccountBlockRepository accountBlockRepository,
            UserRepository userRepository,
            AuditService auditService) {

        this.accountBlockRepository = accountBlockRepository;
        this.userRepository = userRepository;
        this.auditService = auditService;
    }

    @Transactional
    public void blockUser(
            Integer userId,
            Integer actorId,
            String reason,
            Instant blockedUntil) {

        // Check that the target user exists.
        User targetUser = userId == null
                ? null
                : userRepository.findById(userId).orElse(null);
        if (targetUser == null) {
            throw new IllegalArgumentException("User not found");
        }

        // Check that the acting employee exists.
        User actor = actorId == null
                ? null
                : userRepository.findById(actorId).orElse(null);
        if (actor == null) {
            throw new IllegalArgumentException("Actor not found");
        }

        if (userId.equals(actorId)) {
            throw new IllegalArgumentException("Cannot block your own account");
        }

        if (actor.getRole() == Role.SUPPORT && targetUser.getRole() == Role.ADMIN) {
            throw new AccessDeniedException("Support users cannot block admin accounts");
        }

        // A reason is required.
        if (reason == null || reason.isBlank()) {
            throw new IllegalArgumentException("A reason is required");
        }

        Instant now = Instant.now();

        // Expiration must be in the future.
        if (blockedUntil != null && !blockedUntil.isAfter(now)) {
            throw new IllegalArgumentException(
                    "Block expiration must be in the future"
            );
        }

        // Check whether the user already has an active block.
        var existingBlock = accountBlockRepository
                .findFirstActiveBlockByUserId(userId, now);

        if (existingBlock.isPresent()) {
            throw new IllegalStateException("User is already blocked");
        }

        // Create the new block.
        AccountBlock block = new AccountBlock();
        block.setUserId(userId);
        block.setBlockedBy(actorId);
        block.setBlockType("MANUAL");
        block.setReason(reason);
        block.setBlockedUntil(blockedUntil);

        accountBlockRepository.save(block);

        // Record the action.
        auditService.log(
                actorId.longValue(),
                "BLOCK_ACCOUNT",
                "USER",
                userId.toString(),
                reason
        );
    }

    @Transactional
    public void unblockUser(Integer userId, Integer actorId) {

        // Check that the target user exists.
        if (userId == null || !userRepository.existsById(userId)) {
            throw new IllegalArgumentException("User not found");
        }

        // Check that the acting employee exists.
        if (actorId == null || !userRepository.existsById(actorId)) {
            throw new IllegalArgumentException("Actor not found");
        }

        Instant now = Instant.now();

        // Find an active block only.
        AccountBlock block = accountBlockRepository
                .findFirstActiveBlockByUserId(userId, now)
                .orElseThrow(() ->
                        new IllegalStateException("User is not currently blocked")
                );

        // Mark the block as manually lifted.
        block.setUnblockedAt(now);
        block.setUnblockedBy(actorId);

        accountBlockRepository.save(block);

        // Record the action.
        auditService.log(
                actorId.longValue(),
                "UNBLOCK_ACCOUNT",
                "USER",
                userId.toString(),
                "Account unblocked"
        );
    }
}