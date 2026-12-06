package com.paylink.mocks.electroco.repositories;

import com.paylink.mocks.electroco.models.Payment;
import org.springframework.stereotype.Repository;

import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiFunction;

@Repository
public class PaymentRepository {

    private final Map<String, Payment> payments = new ConcurrentHashMap<>();

    public void save(Payment payment) {
        payments.put(payment.getPaymentRef(), payment);
    }

    public Payment compute(String paymentRef, BiFunction<String, Payment, Payment> remappingFunction) {
        return payments.compute(paymentRef, remappingFunction);
    }

    public Optional<Payment> findByPaymentRef(String paymentRef) {
        return Optional.ofNullable(payments.get(paymentRef));
    }

    public boolean existsByPaymentRef(String paymentRef) {
        return payments.containsKey(paymentRef);
    }

    public Map<String, Payment> findAll() {
        return Map.copyOf(payments);
    }
}