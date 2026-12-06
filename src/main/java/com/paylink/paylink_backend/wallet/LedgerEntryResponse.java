package com.paylink.paylink_backend.wallet;

import java.math.BigDecimal;
import java.time.Instant;

public record LedgerEntryResponse(
        Long entryId,
        String entryType,
        BigDecimal availableDelta,
        BigDecimal heldDelta,
        Long paymentId,
        Long topUpId,
        Instant createdAt
) {
}