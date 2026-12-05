package com.paylink.paylink_backend.common.repository;

import com.paylink.paylink_backend.common.entity.FeeRule;
import org.springframework.data.jpa.repository.JpaRepository;

public interface FeeRuleRepository extends JpaRepository<FeeRule, Integer> {
}
