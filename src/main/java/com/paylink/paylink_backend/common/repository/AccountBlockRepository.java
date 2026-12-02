package com.paylink.paylink_backend.common.repository;

import com.paylink.paylink_backend.common.entity.AccountBlock;
import java.time.LocalDateTime;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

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