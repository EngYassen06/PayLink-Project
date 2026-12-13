package com.paylink.mocks.aquaco.repositories;

import com.paylink.mocks.aquaco.models.WaterBill;
import jakarta.annotation.PostConstruct;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Collection;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

@Repository
public class WaterBillRepository {

    private final ConcurrentHashMap<String, WaterBill> byBillId = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, WaterBill> byAccountNumber = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, WaterBill> byPaymentRef = new ConcurrentHashMap<>();

    @PostConstruct
    public void seed() {
        byBillId.clear();
        byAccountNumber.clear();
        byPaymentRef.clear();

        save(new WaterBill("AQ-BILL-001", "WTR-1001", "Ahmed Hassan", "12 Nile St, Giza", 24.5, new BigDecimal("145.50"), "2026-11", LocalDate.of(2026, 12, 25)));
        save(new WaterBill("AQ-BILL-002", "WTR-1002", "Sara Mahmoud", "45 Heliopolis, Cairo", 18.0, new BigDecimal("98.00"), "2026-11", LocalDate.of(2026, 12, 25)));
        save(new WaterBill("AQ-BILL-003", "WTR-1003", "Omar Khaled", "8 Smouha, Alexandria", 35.0, new BigDecimal("210.75"), "2026-11", LocalDate.of(2026, 12, 28)));
    }

    public void save(WaterBill bill) {
        byBillId.put(bill.getBillId(), bill);
        byAccountNumber.put(bill.getAccountNumber(), bill);
        if (bill.getPaymentRef() != null && !bill.getPaymentRef().isBlank()) {
            byPaymentRef.put(bill.getPaymentRef(), bill);
        }
    }

    public Optional<WaterBill> findByAccountNumber(String accountNumber) {
        return Optional.ofNullable(byAccountNumber.get(accountNumber));
    }

    public Optional<WaterBill> findByBillId(String billId) {
        return Optional.ofNullable(byBillId.get(billId));
    }

    public Optional<WaterBill> findByPaymentRef(String paymentRef) {
        return Optional.ofNullable(byPaymentRef.get(paymentRef));
    }

    public Collection<WaterBill> findAll() {
        return byBillId.values();
    }
}