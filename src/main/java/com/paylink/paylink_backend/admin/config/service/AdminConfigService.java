package com.paylink.paylink_backend.admin.config.service;

import com.paylink.paylink_backend.admin.config.dto.SystemConfigResponse;
import com.paylink.paylink_backend.audit.AuditService;
import com.paylink.paylink_backend.common.entity.SystemConfig;
import com.paylink.paylink_backend.common.exception.ResourceNotFoundException;
import com.paylink.paylink_backend.common.repository.SystemConfigRepository;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AdminConfigService {

    public static final String KEY_DAILY_BASIC = "limit.daily.basic";
    public static final String KEY_DAILY_VERIFIED = "limit.daily.verified";
    public static final String KEY_GLOBAL_MIN = "payment.global_min_amount";
    public static final String KEY_GLOBAL_MAX = "payment.global_max_amount";
    public static final String KEY_VELOCITY_MAX_PAYMENTS = "velocity.max_payments";
    public static final String KEY_VELOCITY_WINDOW_SECONDS = "velocity.window_seconds";
    public static final String KEY_VELOCITY_BLOCK_MINUTES = "velocity.block_minutes";
    public static final String KEY_BILLER_DEFAULT_TIMEOUT_SECONDS = "biller.default_timeout_seconds";
    public static final String KEY_RETRY_MAX_ATTEMPTS = "retry.unknown.max_attempts";
    public static final String KEY_RETRY_OFFSETS_MINUTES = "retry.unknown.offsets_minutes";
    public static final String KEY_NOTIFICATION_MAX_RETRIES = "notification.max_retries";
    public static final String KEY_COMMISSION_AGENT_RATE = "commission.agent_rate";
    public static final String AUDIT_ACTION = "SYSTEM_CONFIG_UPDATED";
    public static final String AUDIT_ENTITY_TYPE = "SYSTEM_CONFIG";

    private static final Set<String> POSITIVE_LIMIT_KEYS = Set.of(
            KEY_DAILY_BASIC,
            KEY_DAILY_VERIFIED,
            KEY_GLOBAL_MIN,
            KEY_GLOBAL_MAX
    );

    private static final Set<String> POSITIVE_INT_KEYS = Set.of(
            KEY_VELOCITY_MAX_PAYMENTS,
            KEY_VELOCITY_WINDOW_SECONDS,
            KEY_VELOCITY_BLOCK_MINUTES,
            KEY_BILLER_DEFAULT_TIMEOUT_SECONDS,
            KEY_RETRY_MAX_ATTEMPTS,
            KEY_NOTIFICATION_MAX_RETRIES
    );

    private static final Set<String> RATE_KEYS = Set.of(
            KEY_COMMISSION_AGENT_RATE
    );

    private final SystemConfigRepository systemConfigRepository;
    private final AuditService auditService;

    public AdminConfigService(
            SystemConfigRepository systemConfigRepository,
            AuditService auditService) {
        this.systemConfigRepository = systemConfigRepository;
        this.auditService = auditService;
    }

    @Transactional(readOnly = true)
    public List<SystemConfigResponse> getAllConfigs() {
        return systemConfigRepository.findAll().stream()
                .map(this::toResponse)
                .toList();
    }

    @Transactional
    public SystemConfigResponse updateConfig(String configKey, String newValue, Long adminUserId) {
        SystemConfig config = systemConfigRepository.findById(configKey)
                .orElseThrow(() -> new ResourceNotFoundException("System config not found: " + configKey));

        if (newValue == null || newValue.isBlank()) {
            throw new IllegalArgumentException("Configuration value must not be blank");
        }
        String trimmedValue = newValue.trim();

        validateValueType(config.getValueType(), trimmedValue);
        validateBusinessInvariants(configKey, trimmedValue);

        String oldValue = config.getConfigValue();
        config.setConfigValue(trimmedValue);
        config.setUpdatedBy(adminUserId != null ? adminUserId.intValue() : null);
        config.setUpdatedAt(LocalDateTime.now(ZoneOffset.UTC));

        SystemConfig saved = systemConfigRepository.save(config);

        auditService.log(
                adminUserId,
                AUDIT_ACTION,
                AUDIT_ENTITY_TYPE,
                configKey,
                "Updated system_config " + configKey,
                oldValue,
                trimmedValue
        );

        return toResponse(saved);
    }

    private void validateValueType(String valueType, String value) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("Configuration value must not be blank");
        }

        switch (valueType.toUpperCase()) {
            case "DECIMAL" -> parseDecimal(value);
            case "INTEGER" -> parseInteger(value);
            case "STRING" -> {
                // Non-blank check above is sufficient
            }
            default -> throw new IllegalArgumentException("Unsupported value_type: " + valueType);
        }
    }

    private void validateBusinessInvariants(String configKey, String newValue) {
        if (POSITIVE_LIMIT_KEYS.contains(configKey)) {
            validatePositiveLimit(configKey, newValue);
        } else if (POSITIVE_INT_KEYS.contains(configKey)) {
            long candidate = parseInteger(newValue);
            if (candidate <= 0) {
                throw new IllegalArgumentException(configKey + " must be greater than 0");
            }
        } else if (RATE_KEYS.contains(configKey)) {
            BigDecimal rate = parseDecimal(newValue);
            if (rate.compareTo(BigDecimal.ZERO) <= 0 || rate.compareTo(BigDecimal.ONE) > 0) {
                throw new IllegalArgumentException(configKey + " must be greater than 0 and at most 1");
            }
        } else if (KEY_RETRY_OFFSETS_MINUTES.equals(configKey)) {
            validatePositiveIntList(configKey, newValue);
        }
    }

    private void validatePositiveLimit(String configKey, String newValue) {
        BigDecimal candidate = parseDecimal(newValue);
        if (candidate.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException(configKey + " must be greater than 0");
        }

        if (KEY_GLOBAL_MIN.equals(configKey)) {
            BigDecimal currentMax = getDecimalConfig(KEY_GLOBAL_MAX);
            if (candidate.compareTo(currentMax) > 0) {
                throw new IllegalArgumentException(
                        "payment.global_min_amount cannot exceed payment.global_max_amount");
            }
        } else if (KEY_GLOBAL_MAX.equals(configKey)) {
            BigDecimal currentMin = getDecimalConfig(KEY_GLOBAL_MIN);
            if (candidate.compareTo(currentMin) < 0) {
                throw new IllegalArgumentException(
                        "payment.global_max_amount cannot be less than payment.global_min_amount");
            }
        } else if (KEY_DAILY_BASIC.equals(configKey)) {
            BigDecimal currentVerified = getDecimalConfig(KEY_DAILY_VERIFIED);
            if (candidate.compareTo(currentVerified) > 0) {
                throw new IllegalArgumentException(
                        "limit.daily.basic cannot exceed limit.daily.verified");
            }
        } else if (KEY_DAILY_VERIFIED.equals(configKey)) {
            BigDecimal currentBasic = getDecimalConfig(KEY_DAILY_BASIC);
            if (candidate.compareTo(currentBasic) < 0) {
                throw new IllegalArgumentException(
                        "limit.daily.verified cannot be less than limit.daily.basic");
            }
        }
    }

    private void validatePositiveIntList(String configKey, String value) {
        String[] parts = value.split(",", -1);
        for (String part : parts) {
            String token = part.trim();
            try {
                int parsed = Integer.parseInt(token);
                if (parsed <= 0) {
                    throw new IllegalArgumentException(
                            configKey + " must contain only positive integers");
                }
            } catch (NumberFormatException ex) {
                throw new IllegalArgumentException(
                        configKey + " must be a comma-separated list of positive integers", ex);
            }
        }
    }

    private BigDecimal getDecimalConfig(String key) {
        SystemConfig paired = systemConfigRepository.findById(key)
                .orElseThrow(() -> new IllegalStateException("Required paired config missing: " + key));
        return parseDecimal(paired.getConfigValue());
    }

    private BigDecimal parseDecimal(String value) {
        try {
            return new BigDecimal(value.trim());
        } catch (NumberFormatException ex) {
            throw new IllegalArgumentException("Invalid DECIMAL value: " + value, ex);
        }
    }

    private long parseInteger(String value) {
        try {
            return Long.parseLong(value.trim());
        } catch (NumberFormatException ex) {
            throw new IllegalArgumentException("Invalid INTEGER value: " + value, ex);
        }
    }

    private SystemConfigResponse toResponse(SystemConfig config) {
        return new SystemConfigResponse(
                config.getConfigKey(),
                config.getConfigValue(),
                config.getValueType(),
                config.getDescription(),
                config.getUpdatedBy(),
                config.getUpdatedAt()
        );
    }
}