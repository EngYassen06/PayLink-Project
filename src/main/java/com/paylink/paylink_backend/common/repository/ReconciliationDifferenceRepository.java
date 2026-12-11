package com.paylink.paylink_backend.common.repository;

import com.paylink.paylink_backend.common.entity.ReconciliationDifference;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface ReconciliationDifferenceRepository extends JpaRepository<ReconciliationDifference, Long> {

    List<ReconciliationDifference> findBySettlementFileIdOrderByIdAsc(Integer settlementFileId);
}