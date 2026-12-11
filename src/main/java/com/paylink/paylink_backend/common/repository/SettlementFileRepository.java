package com.paylink.paylink_backend.common.repository;

import com.paylink.paylink_backend.common.entity.SettlementFile;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.List;

public interface SettlementFileRepository extends JpaRepository<SettlementFile, Integer> {

    boolean existsByBillerIdAndFileName(Integer billerId, String fileName);

    @Query("""
            SELECT sf FROM SettlementFile sf
            JOIN FETCH sf.biller b
            WHERE (:billerId IS NULL OR b.id = :billerId)
              AND (:settlementDate IS NULL OR sf.settlementDate = :settlementDate)
            ORDER BY sf.receivedAt DESC, sf.id DESC
            """)
    List<SettlementFile> findReportsByFilter(
            @Param("billerId") Integer billerId,
            @Param("settlementDate") LocalDate settlementDate
    );
}