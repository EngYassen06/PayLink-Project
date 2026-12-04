package com.paylink.paylink_backend.common.repository;

import com.paylink.paylink_backend.common.entity.LedgerEntry;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.util.List;

public interface LedgerEntryRepository extends JpaRepository<LedgerEntry, Long> {

    @Query("SELECT COALESCE(SUM(e.availableDelta), 0) FROM LedgerEntry e WHERE e.walletId = :walletId")
    BigDecimal calculateAvailableBalance(@Param("walletId") Integer walletId);

    @Query("SELECT COALESCE(SUM(e.heldDelta), 0) FROM LedgerEntry e WHERE e.walletId = :walletId")
    BigDecimal calculateHeldBalance(@Param("walletId") Integer walletId);

    @Query("SELECT COALESCE(SUM(e.heldDelta), 0) FROM LedgerEntry e "
            + "WHERE e.walletId = :walletId AND e.paymentId = :paymentId")
    BigDecimal calculatePaymentHeldBalance(
            @Param("walletId") Integer walletId,
            @Param("paymentId") Long paymentId);

    boolean existsByPostingKey(String postingKey);

    List<LedgerEntry> findByWalletIdOrderByCreatedAtDescEntryIdDesc(Integer walletId);
}