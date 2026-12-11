package com.paylink.paylink_backend.common.repository;

import com.paylink.paylink_backend.common.entity.SettlementRecord;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface SettlementRecordRepository extends JpaRepository<SettlementRecord, Long> {

    List<SettlementRecord> findBySettlementFileId(Integer settlementFileId);
}