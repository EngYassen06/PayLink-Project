package com.paylink.paylink_backend.audit;

public interface AuditService {
    void log(Long userId, String action, String entityType, String entityId, String details);

    void log(
            Long userId,
            String action,
            String entityType,
            String entityId,
            String details,
            String oldValue,
            String newValue
    );
}