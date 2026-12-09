package com.paylink.mocks.electroco.services;

import com.paylink.mocks.electroco.dtos.SettlementResponse;
import com.paylink.mocks.electroco.dtos.SettlementTransactionDto;
import com.paylink.mocks.electroco.models.Payment;
import com.paylink.mocks.electroco.models.enums.PaymentStatus;
import com.paylink.mocks.electroco.repositories.PaymentRepository;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.Comparator;
import java.util.List;

@Service
public class SettlementService {
    private final PaymentRepository paymentRepository;

    public SettlementService(PaymentRepository paymentRepository) {
        this.paymentRepository = paymentRepository;
    }

    public SettlementResponse generateSettlement() {
        List<Payment> allPayments = paymentRepository.findAll().values().stream()
                .sorted(Comparator.comparing(Payment::getCreatedAt))
                .toList();

        int total = allPayments.size();
        int successful = 0;
        int failed = 0;
        BigDecimal totalSuccessAmount = BigDecimal.ZERO;

        for (Payment p : allPayments) {
            if (p.getStatus() == PaymentStatus.SUCCESS) {
                successful++;
                totalSuccessAmount = totalSuccessAmount.add(p.getAmount());
            } else if (p.getStatus() == PaymentStatus.FAILED) {
                failed++;
            }
        }

        List<SettlementTransactionDto> dtos = allPayments.stream()
                .map(p -> new SettlementTransactionDto(
                        p.getPaymentRef(),
                        p.getMeterNumber(),
                        p.getAmount(),
                        p.getStatus(),
                        p.getCreatedAt()
                ))
                .toList();

        return new SettlementResponse(
                "EGP",
                total,
                successful,
                failed,
                totalSuccessAmount,
                dtos
        );
    }
}