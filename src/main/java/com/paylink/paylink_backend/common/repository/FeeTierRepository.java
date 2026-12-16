package com.paylink.paylink_backend.common.repository;

import com.paylink.paylink_backend.common.entity.FeeTier;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface FeeTierRepository extends JpaRepository<FeeTier, Integer> {

    List<FeeTier> findByFeeRule_Id(Integer feeRuleId);

    void deleteByFeeRule_Id(Integer feeRuleId);
}
