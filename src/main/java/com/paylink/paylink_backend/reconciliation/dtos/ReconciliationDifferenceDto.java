package com.paylink.paylink_backend.reconciliation.dtos;

import com.paylink.paylink_backend.common.entity.ReconciliationDifference;

import java.time.Instant;

public record ReconciliationDifferenceDto(
        Long differenceId,
        Long settlementRecordId,
        Long paymentId,
        String paymentReference,
        String differenceType,
        String detail,
        String reviewStatus,
        Instant createdAt
) {
    public static ReconciliationDifferenceDto from(ReconciliationDifference difference) {
        String ref = null;
        if (difference.getSettlementRecord() != null) {
            ref = difference.getSettlementRecord().getPaymentReference();
        } else if (difference.getPayment() != null) {
            ref = difference.getPayment().getPaymentReference();
        }

        return new ReconciliationDifferenceDto(
                difference.getId(),
                difference.getSettlementRecord() != null ? difference.getSettlementRecord().getId() : null,
                difference.getPayment() != null ? difference.getPayment().getId() : null,
                ref,
                difference.getDifferenceType(),
                difference.getDetail(),
                difference.getReviewStatus(),
                difference.getCreatedAt()
        );
    }
}