package com.paylink.paylink_backend.common.repository;

import com.paylink.paylink_backend.common.entity.AccountBlock;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Optional;

public interface AccountBlockRepository extends JpaRepository<AccountBlock, Integer> {

    @Query("""
            SELECT b FROM AccountBlock b
            WHERE b.userId = :userId
            AND b.unblockedAt IS NULL
            AND (b.blockedUntil IS NULL OR b.blockedUntil > :now)
            ORDER BY b.blockedAt DESC
            """)
    Optional<AccountBlock> findFirstActiveBlockByUserId(
            @Param("userId") Integer userId,
            @Param("now") Instant now
    );
}