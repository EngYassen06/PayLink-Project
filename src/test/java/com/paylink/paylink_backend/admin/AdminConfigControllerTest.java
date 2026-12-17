package com.paylink.paylink_backend.admin;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.paylink.paylink_backend.admin.config.controller.AdminConfigController;
import com.paylink.paylink_backend.admin.config.dto.SystemConfigResponse;
import com.paylink.paylink_backend.admin.config.dto.UpdateSystemConfigRequest;
import com.paylink.paylink_backend.admin.config.service.AdminConfigService;
import com.paylink.paylink_backend.common.entity.User;
import com.paylink.paylink_backend.common.exception.ResourceNotFoundException;
import com.paylink.paylink_backend.common.repository.UserRepository;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.server.ResponseStatusException;

class AdminConfigControllerTest {

    private AdminConfigService adminConfigService;
    private UserRepository userRepository;
    private AdminConfigController controller;

    @BeforeEach
    void setUp() {
        adminConfigService = mock(AdminConfigService.class);
        userRepository = mock(UserRepository.class);
        controller = new AdminConfigController(adminConfigService, userRepository);

        User admin = new User();
        admin.setUserId(1);
        admin.setEmail("admin@paylink.local");

        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken("admin@paylink.local", null, List.of())
        );
        when(userRepository.findByEmail("admin@paylink.local"))
                .thenReturn(Optional.of(admin));
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void controller_isProtectedByAdminRole() {
        PreAuthorize annotation = AdminConfigController.class.getAnnotation(PreAuthorize.class);
        assertNotNull(annotation);
        assertEquals("hasRole('ADMIN')", annotation.value());
    }

    @Test
    void getAllConfigs_returnsAllConfigs() {
        List<SystemConfigResponse> configs = List.of(
                new SystemConfigResponse(
                        "limit.daily.basic", "1000.00", "DECIMAL",
                        "Basic daily limit", 1, LocalDateTime.now()),
                new SystemConfigResponse(
                        "limit.daily.verified", "5000.00", "DECIMAL",
                        "Verified daily limit", 1, LocalDateTime.now())
        );

        when(adminConfigService.getAllConfigs()).thenReturn(configs);

        ResponseEntity<List<SystemConfigResponse>> response = controller.getAllConfigs();

        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertNotNull(response.getBody());
        assertEquals(2, response.getBody().size());
        assertEquals(configs, response.getBody());
        verify(adminConfigService).getAllConfigs();
    }

    @Test
    void updateConfig_validRequest_returnsUpdatedConfig() {
        UpdateSystemConfigRequest request = new UpdateSystemConfigRequest("2500.00");
        SystemConfigResponse expected = new SystemConfigResponse(
                "limit.daily.basic", "2500.00", "DECIMAL",
                "Basic daily limit", 1, LocalDateTime.now()
        );

        when(adminConfigService.updateConfig("limit.daily.basic", "2500.00", 1L))
                .thenReturn(expected);

        ResponseEntity<SystemConfigResponse> response =
                controller.updateConfig("limit.daily.basic", request);

        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertEquals(expected, response.getBody());
        verify(adminConfigService).updateConfig("limit.daily.basic", "2500.00", 1L);
    }

    @Test
    void updateConfig_unknownKey_throwsResourceNotFoundException() {
        UpdateSystemConfigRequest request = new UpdateSystemConfigRequest("100.00");

        when(adminConfigService.updateConfig("unknown.key", "100.00", 1L))
                .thenThrow(new ResourceNotFoundException("System config not found: unknown.key"));

        assertThrows(
                ResourceNotFoundException.class,
                () -> controller.updateConfig("unknown.key", request)
        );
    }

    @Test
    void updateConfig_invalidValue_throwsIllegalArgumentException() {
        UpdateSystemConfigRequest request = new UpdateSystemConfigRequest("-50.00");

        when(adminConfigService.updateConfig("payment.global_min_amount", "-50.00", 1L))
                .thenThrow(new IllegalArgumentException("payment.global_min_amount must be greater than 0"));

        assertThrows(
                IllegalArgumentException.class,
                () -> controller.updateConfig("payment.global_min_amount", request)
        );
    }

    @Test
    void updateConfig_authenticatedAdminNotFound_throwsUnauthorized() {
        when(userRepository.findByEmail("admin@paylink.local"))
                .thenReturn(Optional.empty());

        UpdateSystemConfigRequest request = new UpdateSystemConfigRequest("2500.00");

        ResponseStatusException ex = assertThrows(
                ResponseStatusException.class,
                () -> controller.updateConfig("limit.daily.basic", request)
        );

        assertEquals(HttpStatus.UNAUTHORIZED, ex.getStatusCode());
        verify(adminConfigService, never()).updateConfig("limit.daily.basic", "2500.00", 1L);
    }

    @Test
    void updateConfig_missingAuthentication_throwsUnauthorized() {
        SecurityContextHolder.clearContext();

        UpdateSystemConfigRequest request = new UpdateSystemConfigRequest("2500.00");

        ResponseStatusException ex = assertThrows(
                ResponseStatusException.class,
                () -> controller.updateConfig("limit.daily.basic", request)
        );

        assertEquals(HttpStatus.UNAUTHORIZED, ex.getStatusCode());
        verify(adminConfigService, never()).updateConfig("limit.daily.basic", "2500.00", 1L);
    }
}