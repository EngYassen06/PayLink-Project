package com.paylink.mocks.aquaco.services;

import com.paylink.mocks.aquaco.dtos.PayWaterBillResponse;
import com.paylink.mocks.aquaco.dtos.SettlementResponse;
import com.paylink.mocks.aquaco.models.WaterBill;
import com.paylink.mocks.aquaco.models.enums.WaterBillStatus;
import com.paylink.mocks.aquaco.repositories.WaterBillRepository;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.Comparator;
import java.util.List;

@Service
public class SettlementService {

    private final WaterBillRepository repository;

    public SettlementService(WaterBillRepository repository) {
        this.repository = repository;
    }

    public SettlementResponse generateSettlement() {
        List<WaterBill> paidBills = repository.findAll().stream()
                .filter(b -> b.getStatus() == WaterBillStatus.PAID)
                .sorted(Comparator.comparing(WaterBill::getPaidAt))
                .toList();

        BigDecimal totalAmount = paidBills.stream()
                .map(WaterBill::getAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        List<PayWaterBillResponse> transactions = paidBills.stream()
                .map(b -> new PayWaterBillResponse(
                        b.getBillId(),
                        b.getAccountNumber(),
                        b.getPaymentRef(),
                        b.getAmount(),
                        "EGP",
                        b.getStatus().name(),
                        b.getPaidAt(),
                        "Settled"
                ))
                .toList();

        return new SettlementResponse(
                "EGP",
                paidBills.size(),
                totalAmount,
                transactions
        );
    }
}