package com.paylink.paylink_backend.support;

import com.paylink.paylink_backend.common.entity.User;
import com.paylink.paylink_backend.common.repository.UserRepository;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/admin/users")
public class KycController {

    private final KycService kycService;
    private final UserRepository userRepository;

    public KycController(
            KycService kycService,
            UserRepository userRepository) {
        this.kycService = kycService;
        this.userRepository = userRepository;
    }

    @PatchMapping("/{id}/kyc")
    @PreAuthorize("hasAnyRole('ADMIN', 'SUPPORT')")
    public ResponseEntity<Map<String, String>> verifyUser(
            @PathVariable Integer id,
            Authentication authentication) {

        User actor = userRepository.findByEmail(authentication.getName())
                .orElseThrow(() ->
                        new IllegalStateException("User not found"));

        kycService.verifyUser(id, actor.getUserId());

        return ResponseEntity.ok(
                Map.of("message", "Customer verified successfully")
        );
    }
}