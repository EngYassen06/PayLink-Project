package com.paylink.paylink_backend.reconciliation.controller;

import com.paylink.paylink_backend.common.entity.User;
import com.paylink.paylink_backend.common.exception.ResourceNotFoundException;
import com.paylink.paylink_backend.common.repository.UserRepository;
import com.paylink.paylink_backend.reconciliation.dtos.ReconciliationReportResponse;
import com.paylink.paylink_backend.reconciliation.dtos.RunReconciliationRequest;
import com.paylink.paylink_backend.reconciliation.service.ReconciliationService;
import jakarta.validation.Valid;
import lombok.AllArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;

@RestController
@RequestMapping("/api/reconciliation")
@AllArgsConstructor
public class ReconciliationController {

    private final ReconciliationService reconciliationService;
    private final UserRepository userRepository;

    @PostMapping("/run")
    @PreAuthorize("hasAnyRole('ADMIN', 'SUPPORT')")
    public ResponseEntity<ReconciliationReportResponse> runReconciliation(
            @Valid @RequestBody RunReconciliationRequest request,
            Authentication authentication
    ) {
        Long actorUserId = resolveCurrentUserId(authentication);
        ReconciliationReportResponse response = reconciliationService.runReconciliation(request, actorUserId);
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    @GetMapping("/reports")
    @PreAuthorize("hasAnyRole('ADMIN', 'SUPPORT')")
    public ResponseEntity<List<ReconciliationReportResponse>> getReports(
            @RequestParam(required = false) Integer billerId,
            @RequestParam(required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate settlementDate
    ) {
        return ResponseEntity.ok(reconciliationService.getReports(billerId, settlementDate));
    }

    private Long resolveCurrentUserId(Authentication authentication) {
        if (authentication == null || authentication.getName() == null) {
            return null;
        }
        return userRepository.findByEmail(authentication.getName())
                .map(User::getUserId)
                .map(Integer::longValue)
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));
    }
}