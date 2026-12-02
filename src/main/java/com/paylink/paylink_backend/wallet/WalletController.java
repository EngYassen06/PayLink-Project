package com.paylink.paylink_backend.wallet;

import com.paylink.paylink_backend.common.entity.User;
import com.paylink.paylink_backend.common.exception.ResourceNotFoundException;
import com.paylink.paylink_backend.common.repository.UserRepository;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/wallets")
public class WalletController {

    private final WalletService walletService;
    private final UserRepository userRepository;

    public WalletController(WalletService walletService, UserRepository userRepository) {
        this.walletService = walletService;
        this.userRepository = userRepository;
    }

    @GetMapping("/me")
    @PreAuthorize("hasAnyRole('CUSTOMER', 'AGENT')")
    public ResponseEntity<WalletSummaryResponse> getMyWallet(Authentication authentication) {
        Integer userId = resolveCurrentUserId(authentication);
        return ResponseEntity.ok(walletService.getWalletSummary(userId));
    }

    @PostMapping("/me/top-up")
    @PreAuthorize("hasAnyRole('CUSTOMER', 'AGENT')")
    public ResponseEntity<WalletSummaryResponse> topUpMyWallet(
            Authentication authentication,
            @Valid @RequestBody TopUpRequest request) {
        Integer userId = resolveCurrentUserId(authentication);
        boolean isAgent = hasAgentRole(authentication);
        return ResponseEntity.ok(walletService.topUp(userId, isAgent, request));
    }

    @GetMapping("/me/ledger")
    @PreAuthorize("hasAnyRole('CUSTOMER', 'AGENT')")
    public ResponseEntity<List<LedgerEntryResponse>> getMyLedgerHistory(
            Authentication authentication) {
        Integer userId = resolveCurrentUserId(authentication);
        return ResponseEntity.ok(walletService.getLedgerHistory(userId));
    }

    private Integer resolveCurrentUserId(Authentication authentication) {
        String email = authentication.getName();
        User user = userRepository.findByEmail(email)
                .orElseThrow(() -> new ResourceNotFoundException("Authenticated user not found"));
        return user.getUserId();
    }

    private boolean hasAgentRole(Authentication authentication) {
        return authentication.getAuthorities().stream()
                .anyMatch(auth -> "ROLE_AGENT".equals(auth.getAuthority()));
    }
}