package com.paylink.paylink_backend.payment.dtos;

import com.paylink.paylink_backend.common.entity.PaymentStatusHistory;

import java.time.Instant;

public record PaymentStatusHistoryResponse(
        String fromStatus,
        String toStatus,
        String trigger,
        String changedBy,
        Instant changedAt
) {
    public static PaymentStatusHistoryResponse from(PaymentStatusHistory history) {
        return new PaymentStatusHistoryResponse(
                history.getFromStatus(),
                history.getToStatus(),
                history.getTrigger(),
                history.getChangedBy() != null
                        ? history.getChangedBy().getFullName()
                        : null,
                history.getChangedAt()
        );
    }
}