package com.paylink.paylink_backend.wallet;

import com.paylink.paylink_backend.audit.AuditService;
import com.paylink.paylink_backend.common.entity.LedgerEntry;
import com.paylink.paylink_backend.common.entity.LedgerEntryType;
import com.paylink.paylink_backend.common.entity.Role;
import com.paylink.paylink_backend.common.entity.TopUp;
import com.paylink.paylink_backend.common.entity.TopUpMethod;
import com.paylink.paylink_backend.common.entity.TopUpStatus;
import com.paylink.paylink_backend.common.entity.User;
import com.paylink.paylink_backend.common.entity.Wallet;
import com.paylink.paylink_backend.common.exception.InsufficientFundsException;
import com.paylink.paylink_backend.common.exception.NoActiveHoldException;
import com.paylink.paylink_backend.common.exception.ResourceNotFoundException;
import com.paylink.paylink_backend.common.repository.LedgerEntryRepository;
import com.paylink.paylink_backend.common.repository.TopUpRepository;
import com.paylink.paylink_backend.common.repository.UserRepository;
import com.paylink.paylink_backend.common.repository.WalletRepository;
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
    private final UserRepository userRepository;
    private final PaymentReferenceResolver paymentReferenceResolver;
    private final AuditService auditService;

    public WalletServiceImpl(
            WalletRepository walletRepository,
            LedgerEntryRepository ledgerEntryRepository,
            TopUpRepository topUpRepository,
            UserRepository userRepository,
            PaymentReferenceResolver paymentReferenceResolver,
            AuditService auditService) {
        this.walletRepository = walletRepository;
        this.ledgerEntryRepository = ledgerEntryRepository;
        this.topUpRepository = topUpRepository;
        this.userRepository = userRepository;
        this.paymentReferenceResolver = paymentReferenceResolver;
        this.auditService = auditService;
    }

    @Override
    @Transactional(noRollbackFor = InsufficientFundsException.class)
    public void holdFunds(Long userId, BigDecimal amount, String paymentRef) {
        if (userId == null) {
            throw new IllegalArgumentException("userId is required");
        }
        validatePaymentReference(paymentRef);
        validatePositiveAmount(amount);

        PaymentRefInfo payment = paymentReferenceResolver.resolveByReference(paymentRef);
        if (!payment.customerId().equals(userId.intValue())) {
            throw new IllegalArgumentException("Payment does not belong to user");
        }

        Wallet wallet = lockUserWallet(userId.intValue());

        String postingKey = "HOLD:PAYMENT:" + payment.paymentId();
        if (ledgerEntryRepository.existsByPostingKey(postingKey)) {
            return;
        }

        BigDecimal available = ledgerEntryRepository.calculateAvailableBalance(wallet.getWalletId());
        if (available.compareTo(amount) < 0) {
            throw new InsufficientFundsException("Insufficient available balance to hold funds");
        }

        LedgerEntry entry = new LedgerEntry();
        entry.setWalletId(wallet.getWalletId());
        entry.setPaymentId(payment.paymentId());
        entry.setEntryType(LedgerEntryType.HOLD);
        entry.setAvailableDelta(amount.negate());
        entry.setHeldDelta(amount);
        entry.setPostingKey(postingKey);

        ledgerEntryRepository.save(entry);

        auditService.log(
                userId,
                "WALLET_HOLD",
                "PAYMENT",
                String.valueOf(payment.paymentId()),
                "Held " + amount + " EGP on wallet " + wallet.getWalletId()
                        + " for payment " + paymentRef
        );
    }

    @Override
    @Transactional
    public void captureHold(String paymentRef) {
        validatePaymentReference(paymentRef);
        PaymentRefInfo payment = paymentReferenceResolver.resolveByReference(paymentRef);
        Wallet wallet = lockUserWallet(payment.customerId());

        String postingKey = "CHARGE:PAYMENT:" + payment.paymentId();
        if (ledgerEntryRepository.existsByPostingKey(postingKey)) {
            return;
        }

        BigDecimal paymentHeld = ledgerEntryRepository.calculatePaymentHeldBalance(
                wallet.getWalletId(), payment.paymentId()
        );
        if (paymentHeld.compareTo(BigDecimal.ZERO) <= 0) {
            throw new NoActiveHoldException(
                    "No active hold found for payment reference: " + paymentRef
            );
        }

        LedgerEntry entry = new LedgerEntry();
        entry.setWalletId(wallet.getWalletId());
        entry.setPaymentId(payment.paymentId());
        entry.setEntryType(LedgerEntryType.CHARGE);
        entry.setAvailableDelta(BigDecimal.ZERO);
        entry.setHeldDelta(paymentHeld.negate());
        entry.setPostingKey(postingKey);

        ledgerEntryRepository.save(entry);

        if (payment.feeAmount() != null && payment.feeAmount().compareTo(BigDecimal.ZERO) > 0) {
            walletRepository.findFirstByWalletType("PLATFORM").ifPresent(platformWallet -> {
                String feePostingKey = "FEE_INCOME:PAYMENT:" + payment.paymentId();
                if (!ledgerEntryRepository.existsByPostingKey(feePostingKey)) {
                    LedgerEntry feeEntry = new LedgerEntry();
                    feeEntry.setWalletId(platformWallet.getWalletId());
                    feeEntry.setPaymentId(payment.paymentId());
                    feeEntry.setEntryType(LedgerEntryType.FEE_INCOME);
                    feeEntry.setAvailableDelta(payment.feeAmount());
                    feeEntry.setHeldDelta(BigDecimal.ZERO);
                    feeEntry.setPostingKey(feePostingKey);
                    ledgerEntryRepository.save(feeEntry);
                }
            });
        }

        auditService.log(
                null,
                "WALLET_CAPTURE",
                "PAYMENT",
                String.valueOf(payment.paymentId()),
                "Captured " + paymentHeld + " EGP on wallet " + wallet.getWalletId()
                        + " for payment " + paymentRef
        );
    }

    @Override
    @Transactional
    public void releaseHold(String paymentRef) {
        validatePaymentReference(paymentRef);
        PaymentRefInfo payment = paymentReferenceResolver.resolveByReference(paymentRef);
        Wallet wallet = lockUserWallet(payment.customerId());

        String postingKey = "RELEASE:PAYMENT:" + payment.paymentId();
        if (ledgerEntryRepository.existsByPostingKey(postingKey)) {
            return;
        }

        BigDecimal paymentHeld = ledgerEntryRepository.calculatePaymentHeldBalance(
                wallet.getWalletId(), payment.paymentId()
        );
        if (paymentHeld.compareTo(BigDecimal.ZERO) <= 0) {
            throw new NoActiveHoldException(
                    "No active hold found for payment reference: " + paymentRef
            );
        }

        LedgerEntry entry = new LedgerEntry();
        entry.setWalletId(wallet.getWalletId());
        entry.setPaymentId(payment.paymentId());
        entry.setEntryType(LedgerEntryType.HOLD_RELEASE);
        entry.setAvailableDelta(paymentHeld);
        entry.setHeldDelta(paymentHeld.negate());
        entry.setPostingKey(postingKey);

        ledgerEntryRepository.save(entry);

        auditService.log(
                null,
                "WALLET_RELEASE",
                "PAYMENT",
                String.valueOf(payment.paymentId()),
                "Released " + paymentHeld + " EGP hold on wallet " + wallet.getWalletId()
                        + " for payment " + paymentRef
        );
    }

    @Override
    @Transactional
    public void creditCommission(Long agentId, BigDecimal amount, String paymentRef) {
        if (agentId == null) {
            throw new IllegalArgumentException("agentId is required");
        }
        validatePaymentReference(paymentRef);
        if (amount == null || amount.compareTo(BigDecimal.ZERO) < 0) {
            throw new IllegalArgumentException("Commission amount cannot be negative");
        }
        if (amount.compareTo(BigDecimal.ZERO) == 0) {
            return;
        }

        PaymentRefInfo payment = paymentReferenceResolver.resolveByReference(paymentRef);
        Wallet agentWallet = lockUserWallet(agentId.intValue());
        if (!"AGENT".equals(agentWallet.getWalletType())) {
            throw new IllegalArgumentException("Commission can only be credited to an AGENT wallet");
        }

        String postingKey = "COMMISSION:PAYMENT:" + payment.paymentId() + ":AGENT:" + agentId;
        if (ledgerEntryRepository.existsByPostingKey(postingKey)) {
            return;
        }

        LedgerEntry entry = new LedgerEntry();
        entry.setWalletId(agentWallet.getWalletId());
        entry.setPaymentId(payment.paymentId());
        entry.setEntryType(LedgerEntryType.COMMISSION);
        entry.setAvailableDelta(amount);
        entry.setHeldDelta(BigDecimal.ZERO);
        entry.setPostingKey(postingKey);

        ledgerEntryRepository.save(entry);

        auditService.log(
                null,
                "WALLET_COMMISSION_CREDIT",
                "PAYMENT",
                String.valueOf(payment.paymentId()),
                "Credited " + amount + " EGP commission to agent " + agentId
                        + " (wallet " + agentWallet.getWalletId() + ") for payment " + paymentRef
        );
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
        if (request.method() != TopUpMethod.SIMULATED_CARD) {
            throw new IllegalArgumentException(
                    "Self top-up only supports SIMULATED_CARD; use the agent endpoint for AGENT_CASH"
            );
        }
        if (request.agentId() != null) {
            throw new IllegalArgumentException("agentId must be null for SIMULATED_CARD top-up");
        }

        BigDecimal normalizedAmount = normalizeTopUpAmount(request.amount());
        Wallet wallet = lockUserWallet(userId);

        TopUp topUp = new TopUp();
        topUp.setWalletId(wallet.getWalletId());
        topUp.setAgentId(null);
        topUp.setMethod(TopUpMethod.SIMULATED_CARD);
        topUp.setAmount(normalizedAmount);
        topUp.setStatus(TopUpStatus.COMPLETED);
        topUp.setGatewayReference("SIM-" + UUID.randomUUID());

        return postTopUpAndBuildSummary(
                wallet,
                topUp,
                normalizedAmount,
                userId != null ? userId.longValue() : null,
                "WALLET_TOPUP"
        );
    }

    @Override
    @Transactional
    public WalletSummaryResponse agentCashTopUp(
            Integer agentUserId, Integer customerUserId, BigDecimal amount) {
        BigDecimal normalizedAmount = normalizeTopUpAmount(amount);

        User agent = userRepository.findById(agentUserId)
                .orElseThrow(() -> new ResourceNotFoundException("Agent not found"));
        if (agent.getRole() != Role.AGENT) {
            throw new IllegalArgumentException("Authenticated user is not an AGENT");
        }

        User customer = userRepository.findById(customerUserId)
                .orElseThrow(() -> new ResourceNotFoundException("Customer not found"));
        if (customer.getRole() != Role.CUSTOMER) {
            throw new IllegalArgumentException("Target user is not a CUSTOMER");
        }

        Wallet customerWallet = lockUserWallet(customerUserId);

        TopUp topUp = new TopUp();
        topUp.setWalletId(customerWallet.getWalletId());
        topUp.setAgentId(agentUserId);
        topUp.setMethod(TopUpMethod.AGENT_CASH);
        topUp.setAmount(normalizedAmount);
        topUp.setStatus(TopUpStatus.COMPLETED);

        return postTopUpAndBuildSummary(
                customerWallet,
                topUp,
                normalizedAmount,
                agentUserId != null ? agentUserId.longValue() : null,
                "WALLET_AGENT_CASH_TOPUP"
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

    private WalletSummaryResponse postTopUpAndBuildSummary(
            Wallet wallet,
            TopUp topUp,
            BigDecimal normalizedAmount,
            Long actorUserId,
            String auditAction) {
        TopUp savedTopUp = topUpRepository.save(topUp);

        LedgerEntry entry = new LedgerEntry();
        entry.setWalletId(wallet.getWalletId());
        entry.setTopUpId(savedTopUp.getTopUpId());
        entry.setEntryType(LedgerEntryType.TOPUP);
        entry.setAvailableDelta(normalizedAmount);
        entry.setHeldDelta(BigDecimal.ZERO);
        entry.setPostingKey("TOPUP:" + savedTopUp.getTopUpId());

        ledgerEntryRepository.save(entry);

        String topUpEntityId = savedTopUp.getTopUpId() != null
                ? String.valueOf(savedTopUp.getTopUpId())
                : "WALLET-" + wallet.getWalletId();
        auditService.log(
                actorUserId,
                auditAction,
                "TOPUP",
                topUpEntityId,
                "Topped up " + normalizedAmount + " EGP via " + savedTopUp.getMethod()
                        + " into wallet " + wallet.getWalletId()
        );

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

    private Wallet lockUserWallet(Integer userId) {
        return walletRepository.findByUserIdForUpdate(userId)
                .orElseThrow(() -> new ResourceNotFoundException("Wallet not found for user"));
    }

    private void validatePaymentReference(String paymentRef) {
        if (paymentRef == null || paymentRef.isBlank()) {
            throw new IllegalArgumentException("paymentRef is required");
        }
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
}