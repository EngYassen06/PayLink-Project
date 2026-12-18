package com.paylink.paylink_backend.reconciliation.repository;

import com.paylink.paylink_backend.common.entity.Payment;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface ReconciliationPaymentRepository extends JpaRepository<Payment, Long> {

    Optional<Payment> findByPaymentReference(String paymentReference);

    @Query("""
            SELECT p FROM Payment p
            WHERE p.service.biller.id = :billerId
              AND p.status = 'Completed'
              AND p.createdAt >= :startOfDay
              AND p.createdAt < :endOfDay
            """)
    List<Payment> findCompletedPaymentsForBillerBetween(
            @Param("billerId") Integer billerId,
            @Param("startOfDay") Instant startOfDay,
            @Param("endOfDay") Instant endOfDay
    );

    @Query("""
            SELECT p FROM Payment p
            WHERE p.service.biller.id = :billerId
              AND p.status = 'Unknown'
              AND p.nextActionAt IS NULL
              AND p.createdAt >= :startOfDay
              AND p.createdAt < :endOfDay
            """)
    List<Payment> findUnknownReadyForReconciliationBetween(
            @Param("billerId") Integer billerId,
            @Param("startOfDay") Instant startOfDay,
            @Param("endOfDay") Instant endOfDay
    );
}