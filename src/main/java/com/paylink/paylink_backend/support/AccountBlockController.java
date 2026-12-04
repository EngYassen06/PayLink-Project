package com.paylink.paylink_backend.support;
import jakarta.validation.Valid;
import com.paylink.paylink_backend.common.entity.User;
import com.paylink.paylink_backend.common.repository.UserRepository;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;


import java.util.Map;

@RestController
@RequestMapping("/api/support/users")
public class AccountBlockController {

    private final AccountBlockService accountBlockService;
    private final UserRepository userRepository;

    public AccountBlockController(
            AccountBlockService accountBlockService,
            UserRepository userRepository) {

        this.accountBlockService = accountBlockService;
        this.userRepository = userRepository;
    }

    @PatchMapping("/{id}/block")
    @PreAuthorize("hasAnyRole('SUPPORT', 'ADMIN')")
    public ResponseEntity<Map<String, String>> blockUser(
            @PathVariable Integer id,
            @Valid @RequestBody BlockUserRequest request,
            Authentication authentication) {

        User actor = userRepository.findByEmail(authentication.getName())
                .orElseThrow(() -> new IllegalStateException("User not found"));

        accountBlockService.blockUser(
                id,
                actor.getUserId(),
                request.reason(),
                request.blockedUntil()
        );

        return ResponseEntity.ok(
                Map.of("message", "User blocked successfully")
        );
    }

    @PatchMapping("/{id}/unblock")
    @PreAuthorize("hasAnyRole('SUPPORT', 'ADMIN')")
    public ResponseEntity<Map<String, String>> unblockUser(
            @PathVariable Integer id,
            Authentication authentication) {

        User actor = userRepository.findByEmail(authentication.getName())
                .orElseThrow(() -> new IllegalStateException("User not found"));

        accountBlockService.unblockUser(id, actor.getUserId());

        return ResponseEntity.ok(
                Map.of("message", "User unblocked successfully")
        );
    }
}