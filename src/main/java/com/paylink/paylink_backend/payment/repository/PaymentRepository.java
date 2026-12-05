package com.paylink.paylink_backend.payment.repository;

import com.paylink.paylink_backend.common.entity.Payment;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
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
          AND status NOT IN ('REJECTED', 'FAILED', 'REFUNDED')
        """, nativeQuery = true)
    BigDecimal sumDailyPayments(@Param("customerId") Integer customerId, @Param("startOfDay") LocalDateTime startOfDay);
    long countByCustomerIdAndCreatedAtGreaterThanEqual(Integer customerId, LocalDateTime since);
    Optional<Payment> findByPaymentReferenceAndCustomerEmail(String paymentReference, String email);
    List<Payment> findByCustomerEmailOrderByCreatedAtDesc(String email);
    Optional<Payment> findByIdempotencyKeyAndCustomerEmail(String idempotencyKey, String email);
}
