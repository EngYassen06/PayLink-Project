package com.paylink.paylink_backend.reconciliation.dtos;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;
import java.util.List;

public record RunReconciliationRequest(
        @NotNull(message = "Biller ID is required")
        Integer billerId,

        @NotNull(message = "Settlement date is required")
        LocalDate settlementDate,

        @NotBlank(message = "File name is required")
        @Size(max = 260, message = "File name must not exceed 260 characters")
        String fileName,

        @NotNull(message = "Settlement records list is required")
        @Valid
        List<SettlementRecordItemRequest> records
) {
}