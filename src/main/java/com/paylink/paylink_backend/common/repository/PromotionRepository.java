package com.paylink.paylink_backend.common.repository;

import com.paylink.paylink_backend.common.entity.Promotion;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.Instant;
import java.util.Optional;

public interface PromotionRepository extends JpaRepository<Promotion, Integer> {

    Optional<Promotion> findFirstByBiller_IdAndIsEnabledTrueAndStartsAtLessThanEqualAndEndsAtGreaterThanEqual(
            Integer billerId,
            Instant now1,
            Instant now2
    );
}