package com.paylink.paylink_backend.common.repository;

import com.paylink.paylink_backend.common.entity.AuditLog;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AuditLogRepository extends JpaRepository<AuditLog, Long> {
}