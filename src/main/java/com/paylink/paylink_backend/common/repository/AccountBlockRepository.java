package com.paylink.paylink_backend.common.repository;

import com.paylink.paylink_backend.common.entity.AccountBlock;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Optional;

public interface AccountBlockRepository extends JpaRepository<AccountBlock, Integer> {

    @Query("""
            SELECT COUNT(b) > 0
            FROM AccountBlock b
            WHERE b.userId = :userId    
              AND b.unblockedAt IS NULL
              AND (b.blockedUntil IS NULL OR b.blockedUntil > :now)
            """)
    boolean hasActiveBlock(@Param("userId") Integer userId, @Param("now") Instant now);

    @Query(value = """
            SELECT * FROM account_block
            WHERE user_id = :userId
              AND unblocked_at IS NULL
              AND (blocked_until IS NULL OR blocked_until > :now)
            ORDER BY blocked_at DESC
            LIMIT 1
            """, nativeQuery = true)
    Optional<AccountBlock> findFirstActiveBlockByUserId(
            @Param("userId") Integer userId,
            @Param("now") Instant now
    );
}