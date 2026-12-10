package com.paylink.mocks.toupnet.services;

import com.paylink.mocks.toupnet.dtos.SettlementResponse;
import com.paylink.mocks.toupnet.dtos.TopUpResponse;
import com.paylink.mocks.toupnet.models.TopUpTransaction;
import com.paylink.mocks.toupnet.models.enums.TopUpStatus;
import com.paylink.mocks.toupnet.repositories.TopUpRepository;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.Comparator;
import java.util.List;

@Service
public class SettlementService {

    private final TopUpRepository topUpRepository;

    public SettlementService(TopUpRepository topUpRepository) {
        this.topUpRepository = topUpRepository;
    }

    public SettlementResponse generateSettlement() {
        List<TopUpTransaction> all = topUpRepository.findAll().stream()
                .sorted(Comparator.comparing(TopUpTransaction::getCreatedAt))
                .toList();

        int successCount = 0;
        int failedCount = 0;
        int pendingCount = 0;
        BigDecimal totalSuccessfulAmount = BigDecimal.ZERO;

        for (TopUpTransaction tx : all) {
            if (tx.getStatus() == TopUpStatus.SUCCESS) {
                successCount++;
                totalSuccessfulAmount = totalSuccessfulAmount.add(tx.getAmount());
            } else if (tx.getStatus() == TopUpStatus.FAILED) {
                failedCount++;
            } else {
                pendingCount++;
            }
        }

        List<TopUpResponse> txDtos = all.stream()
                .map(tx -> new TopUpResponse(
                        tx.getPaymentRef(),
                        tx.getPhoneNumber(),
                        tx.getOperator(),
                        tx.getAmount(),
                        "EGP",
                        tx.getStatus().name(),
                        tx.isCallbackDelivered(),
                        tx.getStatus() == TopUpStatus.SUCCESS ? "Top-up completed successfully" : tx.getFailureReason()
                ))
                .toList();

        return new SettlementResponse(
                "EGP",
                all.size(),
                successCount,
                failedCount,
                pendingCount,
                totalSuccessfulAmount,
                txDtos
        );
    }
}