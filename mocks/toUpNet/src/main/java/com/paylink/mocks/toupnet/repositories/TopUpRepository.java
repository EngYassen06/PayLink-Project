package com.paylink.mocks.toupnet.repositories;

import com.paylink.mocks.toupnet.models.TopUpTransaction;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiFunction;

@Repository
public class TopUpRepository {

    private final ConcurrentHashMap<String, TopUpTransaction> store = new ConcurrentHashMap<>();

    public Optional<TopUpTransaction> findByPaymentRef(String paymentRef) {
        return Optional.ofNullable(store.get(paymentRef));
    }

    public TopUpTransaction compute(String paymentRef, BiFunction<String, TopUpTransaction, TopUpTransaction> remappingFunction) {
        return store.compute(paymentRef, remappingFunction);
    }

    public Collection<TopUpTransaction> findAll() {
        return store.values();
    }

    public void clear() {
        store.clear();
    }
}