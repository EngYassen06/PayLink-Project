package com.paylink.paylink_backend.wallet;

import com.paylink.paylink_backend.common.entity.User;
import com.paylink.paylink_backend.common.exception.ResourceNotFoundException;
import com.paylink.paylink_backend.common.repository.UserRepository;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api")
public class WalletController {

    private final WalletService walletService;
    private final UserRepository userRepository;

    public WalletController(WalletService walletService, UserRepository userRepository) {
        this.walletService = walletService;
        this.userRepository = userRepository;
    }

    @GetMapping("/wallets/me")
    @PreAuthorize("hasAnyRole('CUSTOMER', 'AGENT')")
    public ResponseEntity<WalletSummaryResponse> getMyWallet(Authentication authentication) {
        Integer userId = resolveCurrentUserId(authentication);
        return ResponseEntity.ok(walletService.getWalletSummary(userId));
    }

    @PostMapping("/wallets/me/top-up")
    @PreAuthorize("hasAnyRole('CUSTOMER', 'AGENT')")
    public ResponseEntity<WalletSummaryResponse> topUpMyWallet(
            Authentication authentication,
            @Valid @RequestBody TopUpRequest request) {
        Integer userId = resolveCurrentUserId(authentication);
        return ResponseEntity.ok(walletService.topUp(userId, request));
    }

    @PostMapping("/agent/customers/{customerId}/top-up")
    @PreAuthorize("hasRole('AGENT')")
    public ResponseEntity<WalletSummaryResponse> topUpCustomerWallet(
            Authentication authentication,
            @PathVariable Integer customerId,
            @Valid @RequestBody AgentCashTopUpRequest request) {
        Integer agentUserId = resolveCurrentUserId(authentication);
        return ResponseEntity.ok(
                walletService.agentCashTopUp(agentUserId, customerId, request.amount())
        );
    }

    @GetMapping("/wallets/me/ledger")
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
}