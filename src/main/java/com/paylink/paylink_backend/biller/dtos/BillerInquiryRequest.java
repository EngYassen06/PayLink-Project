package com.paylink.paylink_backend.biller.dtos;

import jakarta.validation.constraints.NotNull;
import java.util.Map;

public record BillerInquiryRequest(
        @NotNull(message = "billerId is required")
        Long billerId,

        @NotNull(message = "serviceId is required")
        Long serviceId,

        @NotNull(message = "fields are required")
        Map<String, String> fields
) {
}