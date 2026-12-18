package com.paylink.paylink_backend.biller.dtos;

import java.math.BigDecimal;

public record BillInquiryResponse(
        String billerCode,
        Integer serviceId,
        String customerName,
        String billerReference,
        BigDecimal billAmount,
        BigDecimal feeAmount,
        BigDecimal totalAmount,
        String currency,
        boolean promotionApplied
) {}