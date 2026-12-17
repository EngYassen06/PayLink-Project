package com.paylink.paylink_backend.biller.dtos;

import java.math.BigDecimal;

public record BillInquiryResponse(
        Long billerId,
        String billerCode,
        Long serviceId,
        String customerReference,
        BigDecimal amountDue,
        BigDecimal fee,
        BigDecimal total,
        String currency,
        boolean promoApplied
) {
}