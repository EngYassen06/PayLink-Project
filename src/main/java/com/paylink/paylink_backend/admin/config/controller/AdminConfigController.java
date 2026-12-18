package com.paylink.paylink_backend.admin.config.controller;

import com.paylink.paylink_backend.admin.config.dto.SystemConfigResponse;
import com.paylink.paylink_backend.admin.config.dto.UpdateSystemConfigRequest;
import com.paylink.paylink_backend.admin.config.service.AdminConfigService;
import com.paylink.paylink_backend.common.entity.User;
import com.paylink.paylink_backend.common.repository.UserRepository;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/admin/config")
@PreAuthorize("hasRole('ADMIN')")
public class AdminConfigController {

    private final AdminConfigService adminConfigService;
    private final UserRepository userRepository;

    public AdminConfigController(
            AdminConfigService adminConfigService,
            UserRepository userRepository) {
        this.adminConfigService = adminConfigService;
        this.userRepository = userRepository;
    }

    @GetMapping
    public ResponseEntity<List<SystemConfigResponse>> getAllConfigs() {
        return ResponseEntity.ok(adminConfigService.getAllConfigs());
    }

    @PutMapping("/{configKey}")
    public ResponseEntity<SystemConfigResponse> updateConfig(
            @PathVariable String configKey,
            @Valid @RequestBody UpdateSystemConfigRequest request) {
        Long adminUserId = getAuthenticatedAdminId();
        SystemConfigResponse updated = adminConfigService.updateConfig(
                configKey,
                request.configValue(),
                adminUserId
        );
        return ResponseEntity.ok(updated);
    }

    private Long getAuthenticatedAdminId() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || authentication.getName() == null) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Authenticated admin not found");
        }
        String email = authentication.getName();
        User admin = userRepository.findByEmail(email)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.UNAUTHORIZED, "Authenticated admin not found: " + email));
        return admin.getUserId().longValue();
    }
}