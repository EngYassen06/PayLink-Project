package com.paylink.paylink_backend.integration;

public record BillerPayResponse(
        String status,          // SUCCESS, FAILED, PENDING (للـ Async زي TopUpNet)
        String billerReference,
        String message
) {}