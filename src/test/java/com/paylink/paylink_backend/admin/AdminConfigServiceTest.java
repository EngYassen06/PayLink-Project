package com.paylink.paylink_backend.admin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.paylink.paylink_backend.admin.config.dto.SystemConfigResponse;
import com.paylink.paylink_backend.admin.config.service.AdminConfigService;
import com.paylink.paylink_backend.audit.AuditService;
import com.paylink.paylink_backend.common.entity.SystemConfig;
import com.paylink.paylink_backend.common.exception.ResourceNotFoundException;
import com.paylink.paylink_backend.common.repository.SystemConfigRepository;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class AdminConfigServiceTest {

    private static final Long ADMIN_ID = 42L;

    @Mock
    private SystemConfigRepository systemConfigRepository;

    @Mock
    private AuditService auditService;

    private AdminConfigService service;

    @BeforeEach
    void setUp() {
        service = new AdminConfigService(systemConfigRepository, auditService);
    }

    @Test
    void updateConfig_validDailyBasicLimit_persistsTrimmedValueUpdatesTimestampAndLogsAudit() {
        LocalDateTime before = LocalDateTime.now(ZoneOffset.UTC).minusSeconds(1);
        SystemConfig basic = config("limit.daily.basic", "1000.00", "DECIMAL");
        SystemConfig verified = config("limit.daily.verified", "5000.00", "DECIMAL");

        when(systemConfigRepository.findById("limit.daily.basic")).thenReturn(Optional.of(basic));
        when(systemConfigRepository.findById("limit.daily.verified")).thenReturn(Optional.of(verified));
        when(systemConfigRepository.save(any(SystemConfig.class))).thenAnswer(inv -> inv.getArgument(0));

        SystemConfigResponse result = service.updateConfig("limit.daily.basic", "  2500.00  ", ADMIN_ID);

        assertThat(result.configValue()).isEqualTo("2500.00");
        assertThat(result.updatedBy()).isEqualTo(42);
        assertThat(result.updatedAt()).isNotNull().isAfter(before);
        verify(auditService).log(
                eq(ADMIN_ID),
                eq("SYSTEM_CONFIG_UPDATED"),
                eq("SYSTEM_CONFIG"),
                eq("limit.daily.basic"),
                eq("Updated system_config limit.daily.basic"),
                eq("1000.00"),
                eq("2500.00")
        );
    }

    @Test
    void updateConfig_unknownKey_throwsNotFound() {
        when(systemConfigRepository.findById("unknown.key")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.updateConfig("unknown.key", "100", ADMIN_ID))
                .isInstanceOf(ResourceNotFoundException.class);
        verify(auditService, never()).log(any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    void updateConfig_negativeLimit_throwsIllegalArgument() {
        SystemConfig min = config("payment.global_min_amount", "10.00", "DECIMAL");
        when(systemConfigRepository.findById("payment.global_min_amount")).thenReturn(Optional.of(min));

        assertThatThrownBy(() -> service.updateConfig("payment.global_min_amount", "-5.00", ADMIN_ID))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("greater than 0");
    }

    @Test
    void updateConfig_nonNumericDecimal_throwsIllegalArgument() {
        SystemConfig min = config("payment.global_min_amount", "10.00", "DECIMAL");
        when(systemConfigRepository.findById("payment.global_min_amount")).thenReturn(Optional.of(min));

        assertThatThrownBy(() -> service.updateConfig("payment.global_min_amount", "abc", ADMIN_ID))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Invalid DECIMAL");
    }

    @Test
    void updateConfig_minExceedsMax_throwsIllegalArgument() {
        SystemConfig min = config("payment.global_min_amount", "10.00", "DECIMAL");
        SystemConfig max = config("payment.global_max_amount", "1000.00", "DECIMAL");

        when(systemConfigRepository.findById("payment.global_min_amount")).thenReturn(Optional.of(min));
        when(systemConfigRepository.findById("payment.global_max_amount")).thenReturn(Optional.of(max));

        assertThatThrownBy(() -> service.updateConfig("payment.global_min_amount", "1500.00", ADMIN_ID))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("cannot exceed");
    }

    @Test
    void updateConfig_basicExceedsVerified_throwsIllegalArgument() {
        SystemConfig basic = config("limit.daily.basic", "1000.00", "DECIMAL");
        SystemConfig verified = config("limit.daily.verified", "5000.00", "DECIMAL");

        when(systemConfigRepository.findById("limit.daily.basic")).thenReturn(Optional.of(basic));
        when(systemConfigRepository.findById("limit.daily.verified")).thenReturn(Optional.of(verified));

        assertThatThrownBy(() -> service.updateConfig("limit.daily.basic", "6000.00", ADMIN_ID))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("cannot exceed");
    }

    @Test
    void updateConfig_velocityMaxPaymentsZero_throwsIllegalArgument() {
        SystemConfig cfg = config("velocity.max_payments", "5", "INTEGER");
        when(systemConfigRepository.findById("velocity.max_payments")).thenReturn(Optional.of(cfg));

        assertThatThrownBy(() -> service.updateConfig("velocity.max_payments", "0", ADMIN_ID))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("greater than 0");
    }

    @Test
    void updateConfig_billerTimeoutNegative_throwsIllegalArgument() {
        SystemConfig cfg = config("biller.default_timeout_seconds", "30", "INTEGER");
        when(systemConfigRepository.findById("biller.default_timeout_seconds")).thenReturn(Optional.of(cfg));

        assertThatThrownBy(() -> service.updateConfig("biller.default_timeout_seconds", "-1", ADMIN_ID))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("greater than 0");
    }

    @Test
    void updateConfig_commissionRateOutOfBounds_throwsIllegalArgument() {
        SystemConfig cfg = config("commission.agent_rate", "0.40", "DECIMAL");
        when(systemConfigRepository.findById("commission.agent_rate")).thenReturn(Optional.of(cfg));

        assertThatThrownBy(() -> service.updateConfig("commission.agent_rate", "5", ADMIN_ID))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("at most 1");

        assertThatThrownBy(() -> service.updateConfig("commission.agent_rate", "0", ADMIN_ID))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("greater than 0");
    }

    @Test
    void updateConfig_invalidRetryOffsets_throwsIllegalArgument() {
        SystemConfig cfg = config("retry.unknown.offsets_minutes", "1,5,15", "STRING");
        when(systemConfigRepository.findById("retry.unknown.offsets_minutes")).thenReturn(Optional.of(cfg));

        assertThatThrownBy(() -> service.updateConfig("retry.unknown.offsets_minutes", "1,0,5", ADMIN_ID))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.updateConfig("retry.unknown.offsets_minutes", "1,abc", ADMIN_ID))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.updateConfig("retry.unknown.offsets_minutes", "1,5,", ADMIN_ID))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void updateConfig_validRetryOffsets_persistsSuccessfully() {
        SystemConfig cfg = config("retry.unknown.offsets_minutes", "1,5,15", "STRING");
        when(systemConfigRepository.findById("retry.unknown.offsets_minutes")).thenReturn(Optional.of(cfg));
        when(systemConfigRepository.save(any(SystemConfig.class))).thenAnswer(inv -> inv.getArgument(0));

        SystemConfigResponse result = service.updateConfig("retry.unknown.offsets_minutes", " 2, 10, 30 ", ADMIN_ID);

        assertThat(result.configValue()).isEqualTo("2, 10, 30");
    }

    @Test
    void updateConfig_velocityWindowBlockAndNotificationRetriesNonPositive_throwsIllegalArgument() {
        for (String key : new String[]{
                "velocity.window_seconds",
                "velocity.block_minutes",
                "notification.max_retries"
        }) {
            SystemConfig cfg = config(key, "10", "INTEGER");
            when(systemConfigRepository.findById(key)).thenReturn(Optional.of(cfg));

            assertThatThrownBy(() -> service.updateConfig(key, "0", ADMIN_ID))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("greater than 0");
        }
    }

    private SystemConfig config(String key, String value, String type) {
        SystemConfig cfg = new SystemConfig();
        cfg.setConfigKey(key);
        cfg.setConfigValue(value);
        cfg.setValueType(type);
        return cfg;
    }
}