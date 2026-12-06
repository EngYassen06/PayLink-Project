package com.paylink.paylink_backend.payment.repository;

import com.paylink.paylink_backend.common.entity.PaymentStatusHistory;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;
import java.util.List;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

@Repository
public interface PaymentStatusHistoryRepository extends JpaRepository<PaymentStatusHistory, Long> {
    @Query("""
    SELECT h FROM PaymentStatusHistory h
    LEFT JOIN FETCH h.changedBy
    WHERE h.payment.id = :paymentId
    ORDER BY h.changedAt ASC
    """)
    List<PaymentStatusHistory> findByPaymentIdOrderByChangedAt(
            @Param("paymentId") Long paymentId
    );
}
