package com.paylink.paylink_backend.audit;

import com.paylink.paylink_backend.common.entity.AuditLog;
import com.paylink.paylink_backend.common.repository.AuditLogRepository;
import org.springframework.stereotype.Service;

@Service
public class AuditServiceImpl implements AuditService {

    private final AuditLogRepository auditLogRepository;

    public AuditServiceImpl(AuditLogRepository auditLogRepository) {
        this.auditLogRepository = auditLogRepository;
    }

    @Override
    public void log(Long userId, String action, String entityType,
                    String entityId, String details) {
        log(userId, action, entityType, entityId, details, null, null);
    }

    @Override
    public void log(Long userId, String action, String entityType,
                    String entityId, String details, String oldValue, String newValue) {

        AuditLog auditLog = new AuditLog();

        auditLog.setActorUserId(
                userId == null ? null : Math.toIntExact(userId)
        );

        auditLog.setActorType(userId == null ? "SYSTEM" : "USER");
        auditLog.setAction(action);
        auditLog.setEntityType(entityType);
        auditLog.setEntityId(entityId);
        auditLog.setReason(details);
        auditLog.setOldValue(oldValue);
        auditLog.setNewValue(newValue);

        auditLogRepository.save(auditLog);
    }
}