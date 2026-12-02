package com.paylink.paylink_backend.wallet;

import com.paylink.paylink_backend.common.entity.LedgerEntry;
import com.paylink.paylink_backend.common.entity.LedgerEntryType;
import com.paylink.paylink_backend.common.entity.TopUp;
import com.paylink.paylink_backend.common.entity.TopUpMethod;
import com.paylink.paylink_backend.common.entity.TopUpStatus;
import com.paylink.paylink_backend.common.entity.Wallet;
import com.paylink.paylink_backend.common.exception.InsufficientFundsException;
import com.paylink.paylink_backend.common.exception.ResourceNotFoundException;
import com.paylink.paylink_backend.common.repository.LedgerEntryRepository;
import com.paylink.paylink_backend.common.repository.TopUpRepository;
import com.paylink.paylink_backend.common.repository.WalletRepository;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.UUID;

@Service
public class WalletServiceImpl implements WalletService {

    private final WalletRepository walletRepository;
    private final LedgerEntryRepository ledgerEntryRepository;
    private final TopUpRepository topUpRepository;

    public WalletServiceImpl(
            WalletRepository walletRepository,
            LedgerEntryRepository ledgerEntryRepository,
            TopUpRepository topUpRepository) {
        this.walletRepository = walletRepository;
        this.ledgerEntryRepository = ledgerEntryRepository;
        this.topUpRepository = topUpRepository;
    }

    @Override
    @Transactional
    public void holdFunds(Long userId, Long paymentId, BigDecimal amount) {
        validatePositiveAmount(amount);
        Wallet wallet = lockUserWallet(userId.intValue());

        String postingKey = "HOLD:PAYMENT:" + paymentId;
        if (ledgerEntryRepository.existsByPostingKey(postingKey)) {
            return;
        }

        BigDecimal available = ledgerEntryRepository.calculateAvailableBalance(wallet.getWalletId());
        if (available.compareTo(amount) < 0) {
            throw new InsufficientFundsException("Insufficient available balance to hold funds");
        }

        LedgerEntry entry = new LedgerEntry();
        entry.setWalletId(wallet.getWalletId());
        entry.setPaymentId(paymentId);
        entry.setEntryType(LedgerEntryType.HOLD);
        entry.setAvailableDelta(amount.negate());
        entry.setHeldDelta(amount);
        entry.setPostingKey(postingKey);

        ledgerEntryRepository.save(entry);
    }

    @Override
    @Transactional
    public void captureFunds(Long userId, Long paymentId, BigDecimal amount) {
        validatePositiveAmount(amount);
        Wallet wallet = lockUserWallet(userId.intValue());

        String postingKey = "CHARGE:PAYMENT:" + paymentId;
        if (ledgerEntryRepository.existsByPostingKey(postingKey)) {
            return;
        }

        BigDecimal paymentHeld = ledgerEntryRepository.calculatePaymentHeldBalance(
                wallet.getWalletId(), paymentId
        );
        if (paymentHeld.compareTo(amount) != 0) {
            throw new InsufficientFundsException("No matching held funds found for payment");
        }

        LedgerEntry entry = new LedgerEntry();
        entry.setWalletId(wallet.getWalletId());
        entry.setPaymentId(paymentId);
        entry.setEntryType(LedgerEntryType.CHARGE);
        entry.setAvailableDelta(BigDecimal.ZERO);
        entry.setHeldDelta(amount.negate());
        entry.setPostingKey(postingKey);

        ledgerEntryRepository.save(entry);
    }

    @Override
    @Transactional
    public void releaseFunds(Long userId, Long paymentId, BigDecimal amount) {
        validatePositiveAmount(amount);
        Wallet wallet = lockUserWallet(userId.intValue());

        String postingKey = "RELEASE:PAYMENT:" + paymentId;
        if (ledgerEntryRepository.existsByPostingKey(postingKey)) {
            return;
        }

        BigDecimal paymentHeld = ledgerEntryRepository.calculatePaymentHeldBalance(
                wallet.getWalletId(), paymentId
        );
        if (paymentHeld.compareTo(amount) != 0) {
            throw new InsufficientFundsException("No matching held funds found for payment");
        }

        LedgerEntry entry = new LedgerEntry();
        entry.setWalletId(wallet.getWalletId());
        entry.setPaymentId(paymentId);
        entry.setEntryType(LedgerEntryType.HOLD_RELEASE);
        entry.setAvailableDelta(amount);
        entry.setHeldDelta(amount.negate());
        entry.setPostingKey(postingKey);

        ledgerEntryRepository.save(entry);
    }

    @Override
    public void refundFunds(Long userId, Long paymentId, BigDecimal amount) {
        throw new UnsupportedOperationException(
                "Post-completion refunds are not enabled in the current ledger schema"
        );
    }

    @Override
    @Transactional(readOnly = true)
    public WalletSummaryResponse getWalletSummary(Integer userId) {
        Wallet wallet = walletRepository.findByUserId(userId)
                .orElseThrow(() -> new ResourceNotFoundException("Wallet not found for user"));

        BigDecimal available = ledgerEntryRepository.calculateAvailableBalance(wallet.getWalletId());
        BigDecimal held = ledgerEntryRepository.calculateHeldBalance(wallet.getWalletId());

        return new WalletSummaryResponse(
                wallet.getWalletId(),
                wallet.getUserId(),
                wallet.getCurrency(),
                available,
                held
        );
    }

    @Override
    @Transactional
    public WalletSummaryResponse topUp(Integer userId, TopUpRequest request) {
        return topUp(userId, false, request);
    }

    @Override
    @Transactional
    public WalletSummaryResponse topUp(Integer userId, boolean isAgent, TopUpRequest request) {
        BigDecimal normalizedAmount = normalizeTopUpAmount(request.amount());
        validateTopUpAuthorizationAndMethod(userId, isAgent, request);

        Wallet wallet = lockUserWallet(userId);

        TopUp topUp = new TopUp();
        topUp.setWalletId(wallet.getWalletId());
        topUp.setAgentId(request.agentId());
        topUp.setMethod(request.method());
        topUp.setAmount(normalizedAmount);
        topUp.setStatus(TopUpStatus.COMPLETED);
        if (request.method() == TopUpMethod.SIMULATED_CARD) {
            topUp.setGatewayReference("SIM-" + UUID.randomUUID());
        }

        TopUp savedTopUp = topUpRepository.save(topUp);

        LedgerEntry entry = new LedgerEntry();
        entry.setWalletId(wallet.getWalletId());
        entry.setTopUpId(savedTopUp.getTopUpId());
        entry.setEntryType(LedgerEntryType.TOPUP);
        entry.setAvailableDelta(normalizedAmount);
        entry.setHeldDelta(BigDecimal.ZERO);
        entry.setPostingKey("TOPUP:" + savedTopUp.getTopUpId());

        ledgerEntryRepository.save(entry);

        BigDecimal available = ledgerEntryRepository.calculateAvailableBalance(wallet.getWalletId());
        BigDecimal held = ledgerEntryRepository.calculateHeldBalance(wallet.getWalletId());

        return new WalletSummaryResponse(
                wallet.getWalletId(),
                wallet.getUserId(),
                wallet.getCurrency(),
                available,
                held
        );
    }

    @Override
    @Transactional(readOnly = true)
    public List<LedgerEntryResponse> getLedgerHistory(Integer userId) {
        Wallet wallet = walletRepository.findByUserId(userId)
                .orElseThrow(() -> new ResourceNotFoundException("Wallet not found for user"));

        return ledgerEntryRepository
                .findByWalletIdOrderByCreatedAtDescEntryIdDesc(wallet.getWalletId())
                .stream()
                .map(entry -> new LedgerEntryResponse(
                        entry.getEntryId(),
                        entry.getEntryType().name(),
                        entry.getAvailableDelta(),
                        entry.getHeldDelta(),
                        entry.getPaymentId(),
                        entry.getTopUpId(),
                        entry.getCreatedAt()
                ))
                .toList();
    }

    private Wallet lockUserWallet(Integer userId) {
        return walletRepository.findByUserIdForUpdate(userId)
                .orElseThrow(() -> new ResourceNotFoundException("Wallet not found for user"));
    }

    private void validatePositiveAmount(BigDecimal amount) {
        if (amount == null || amount.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("Amount must be greater than zero");
        }
    }

    private BigDecimal normalizeTopUpAmount(BigDecimal amount) {
        validatePositiveAmount(amount);
        if (amount.stripTrailingZeros().scale() > 2) {
            throw new IllegalArgumentException(
                    "Top-up amount cannot have more than 2 decimal places"
            );
        }
        return amount.setScale(2, RoundingMode.UNNECESSARY);
    }

    private void validateTopUpAuthorizationAndMethod(
            Integer userId,
            boolean isAgent,
            TopUpRequest request) {
        if (request.method() == TopUpMethod.AGENT_CASH) {
            if (!isAgent) {
                throw new AccessDeniedException("Only agents can perform AGENT_CASH top-ups");
            }
            if (request.agentId() == null) {
                throw new IllegalArgumentException("agentId is required for AGENT_CASH top-up");
            }
            if (!userId.equals(request.agentId())) {
                throw new AccessDeniedException(
                        "agentId must match the authenticated agent's user ID"
                );
            }
        }
        if (request.method() == TopUpMethod.SIMULATED_CARD && request.agentId() != null) {
            throw new IllegalArgumentException("agentId must be null for SIMULATED_CARD top-up");
        }
    }
}