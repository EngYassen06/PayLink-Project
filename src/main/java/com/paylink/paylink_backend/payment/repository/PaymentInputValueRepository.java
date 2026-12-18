package com.paylink.paylink_backend.payment.repository;

import com.paylink.paylink_backend.common.entity.PaymentInputValue;
import com.paylink.paylink_backend.common.entity.PaymentInputValueId;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface PaymentInputValueRepository extends JpaRepository<PaymentInputValue, PaymentInputValueId> {
    Optional<PaymentInputValue> findByPayment_IdAndServiceInputField_FieldKey(
            Long paymentId,
            String fieldKey
    );
}
