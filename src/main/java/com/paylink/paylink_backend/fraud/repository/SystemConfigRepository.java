package com.paylink.paylink_backend.fraud.repository;

import com.paylink.paylink_backend.common.entity.SystemConfig;
import org.springframework.data.jpa.repository.JpaRepository;

public interface SystemConfigRepository extends JpaRepository<SystemConfig, String> {
}
