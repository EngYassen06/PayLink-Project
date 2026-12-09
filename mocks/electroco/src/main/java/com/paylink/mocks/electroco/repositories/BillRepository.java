
package com.paylink.mocks.electroco.repositories;

import com.paylink.mocks.electroco.models.Bill;
import org.springframework.stereotype.Repository;

import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

@Repository
public class BillRepository {

    private final Map<String, Bill> bills =
            new ConcurrentHashMap<>();

    public void save(Bill bill) {
        bills.put(bill.getMeterNumber(), bill);
    }

    public Optional<Bill> findByMeterNumber(String meterNumber) {
        return Optional.ofNullable(bills.get(meterNumber));
    }

    public Map<String, Bill> findAll() {
        return Map.copyOf(bills);
    }
}
