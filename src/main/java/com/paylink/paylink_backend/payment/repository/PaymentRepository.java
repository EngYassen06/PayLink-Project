package com.paylink.paylink_backend.payment.repository;

import com.paylink.paylink_backend.common.entity.Payment;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

@Repository
public interface PaymentRepository extends JpaRepository<Payment, Long> {
    @Query(value = """
        SELECT COALESCE(SUM(bill_amount + fee_amount), 0)
        FROM payment
        WHERE customer_id = :customerId
          AND created_at >= :startOfDay
          AND status NOT IN ('Initiated', 'Rejected', 'Failed', 'Refunded')
        """, nativeQuery = true)
    BigDecimal sumDailyPayments(@Param("customerId") Integer customerId, @Param("startOfDay") LocalDateTime startOfDay);
    @Query("SELECT COUNT(p) FROM Payment p WHERE p.customer.userId = :customerId AND p.createdAt >= :createdAt")
    long countByCustomerIdAndCreatedAtGreaterThanEqual(@Param("customerId") Integer customerId, @Param("createdAt") Instant createdAt);
    Optional<Payment> findByPaymentReferenceAndCustomerEmail(String paymentReference, String email);
    List<Payment> findByCustomerEmailOrderByCreatedAtDesc(String email);
    List<Payment> findByStatusInAndNextActionAtLessThanEqual(List<String> statuses, Instant now);
    Optional<Payment> findByIdempotencyKeyAndCustomerEmail(String idempotencyKey, String email);
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT p FROM Payment p WHERE p.id = :id")
    Optional<Payment> findByIdForUpdate(@Param("id") Long id);
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT p FROM Payment p WHERE p.paymentReference = :paymentReference")
    Optional<Payment> findByPaymentReferenceForUpdate(@Param("paymentReference") String paymentReference);
    Optional<Payment> findByPaymentReference(String paymentReference);
    @Query("SELECT new com.paylink.paylink_backend.payment.repository.BillerQueryInfo(p.paymentReference, b.code) " +
            "FROM Payment p JOIN p.service s JOIN s.biller b " +
            "WHERE p.id = :id AND p.status IN ('Unknown', 'SentToBiller')")
    Optional<BillerQueryInfo> findQueryInfo(@Param("id") Long id);
}
