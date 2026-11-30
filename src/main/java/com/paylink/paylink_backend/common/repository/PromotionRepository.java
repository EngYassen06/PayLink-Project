package com.paylink.paylink_backend.common.repository;

import com.paylink.paylink_backend.common.entity.Promotion;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PromotionRepository extends JpaRepository<Promotion, Integer> {
}
