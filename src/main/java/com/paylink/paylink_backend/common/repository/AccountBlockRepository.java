package com.paylink.paylink_backend.common.repository;

import com.paylink.paylink_backend.common.entity.AccountBlock;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;

public interface AccountBlockRepository extends JpaRepository<AccountBlock, Integer> {

    @Query("""
            SELECT COUNT(b) > 0
            FROM AccountBlock b
            WHERE b.userId = :userId
              AND b.unblockedAt IS NULL
              AND (b.blockedUntil IS NULL OR b.blockedUntil > :now)
            """)
    boolean hasActiveBlock(@Param("userId") Integer userId, @Param("now") LocalDateTime now);
}