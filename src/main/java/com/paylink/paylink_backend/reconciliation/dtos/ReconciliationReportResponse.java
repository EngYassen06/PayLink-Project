package com.paylink.paylink_backend.reconciliation.dtos;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

public record ReconciliationReportResponse(
        Integer settlementFileId,
        Integer billerId,
        String billerCode,
        LocalDate settlementDate,
        String fileName,
        String status,
        Instant receivedAt,
        int totalRecords,
        int matchedCount,
        int discrepancyCount,
        List<ReconciliationDifferenceDto> discrepancies
) {
}