package com.paylink.paylink_backend.wallet;

import com.paylink.paylink_backend.common.entity.LedgerEntry;
import com.paylink.paylink_backend.common.entity.LedgerEntryType;
import com.paylink.paylink_backend.common.entity.Role;
import com.paylink.paylink_backend.common.entity.TopUp;
import com.paylink.paylink_backend.common.entity.TopUpMethod;
import com.paylink.paylink_backend.common.entity.User;
import com.paylink.paylink_backend.common.entity.Wallet;
import com.paylink.paylink_backend.common.exception.InsufficientFundsException;
import com.paylink.paylink_backend.common.exception.NoActiveHoldException;
import com.paylink.paylink_backend.common.repository.LedgerEntryRepository;
import com.paylink.paylink_backend.common.repository.TopUpRepository;
import com.paylink.paylink_backend.common.repository.UserRepository;
import com.paylink.paylink_backend.common.repository.WalletRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class WalletServiceTest {

    @Mock
    private WalletRepository walletRepository;

    @Mock
    private LedgerEntryRepository ledgerEntryRepository;

    @Mock
    private TopUpRepository topUpRepository;

    @Mock
    private UserRepository userRepository;

    @Mock
    private PaymentReferenceResolver paymentReferenceResolver;

    private WalletServiceImpl walletService;

    @BeforeEach
    void setUp() {
        walletService = new WalletServiceImpl(
                walletRepository,
                ledgerEntryRepository,
                topUpRepository,
                userRepository,
                paymentReferenceResolver
        );
    }

    @Test
    void shouldTopUpWalletWithSimulatedCardAndCreateLedgerEntry() {
        Wallet wallet = new Wallet();
        wallet.setWalletId(1);
        wallet.setUserId(10);
        wallet.setCurrency("EGP");

        when(walletRepository.findByUserIdForUpdate(10)).thenReturn(Optional.of(wallet));
        when(topUpRepository.save(any(TopUp.class))).thenAnswer(inv -> {
            TopUp t = inv.getArgument(0);
            t.setTopUpId(100L);
            return t;
        });
        when(ledgerEntryRepository.calculateAvailableBalance(1))
                .thenReturn(new BigDecimal("500.0000"));
        when(ledgerEntryRepository.calculateHeldBalance(1))
                .thenReturn(BigDecimal.ZERO);

        TopUpRequest request = new TopUpRequest(
                new BigDecimal("500.00"), TopUpMethod.SIMULATED_CARD, null
        );
        WalletSummaryResponse summary = walletService.topUp(10, request);

        assertEquals(new BigDecimal("500.0000"), summary.availableBalance());
        assertEquals(BigDecimal.ZERO, summary.heldBalance());

        ArgumentCaptor<LedgerEntry> entryCaptor = ArgumentCaptor.forClass(LedgerEntry.class);
        verify(ledgerEntryRepository).save(entryCaptor.capture());
        assertEquals(LedgerEntryType.TOPUP, entryCaptor.getValue().getEntryType());
        assertEquals(new BigDecimal("500.00"), entryCaptor.getValue().getAvailableDelta());
    }

    @Test
    void shouldRejectAgentCashOnSelfTopUpEndpoint() {
        TopUpRequest request = new TopUpRequest(
                new BigDecimal("250.00"), TopUpMethod.AGENT_CASH, 10
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> walletService.topUp(10, request)
        );
    }

    @Test
    void shouldCreditCustomerWalletOnAgentCashTopUp() {
        User agent = new User();
        agent.setUserId(99);
        agent.setRole(Role.AGENT);

        User customer = new User();
        customer.setUserId(10);
        customer.setRole(Role.CUSTOMER);

        Wallet customerWallet = new Wallet();
        customerWallet.setWalletId(1);
        customerWallet.setUserId(10);
        customerWallet.setCurrency("EGP");

        when(userRepository.findById(99)).thenReturn(Optional.of(agent));
        when(userRepository.findById(10)).thenReturn(Optional.of(customer));
        when(walletRepository.findByUserIdForUpdate(10)).thenReturn(Optional.of(customerWallet));
        when(topUpRepository.save(any(TopUp.class))).thenAnswer(inv -> {
            TopUp t = inv.getArgument(0);
            t.setTopUpId(101L);
            return t;
        });
        when(ledgerEntryRepository.calculateAvailableBalance(1))
                .thenReturn(new BigDecimal("250.0000"));
        when(ledgerEntryRepository.calculateHeldBalance(1))
                .thenReturn(BigDecimal.ZERO);

        WalletSummaryResponse summary = walletService.agentCashTopUp(
                99, 10, new BigDecimal("250.00")
        );

        assertEquals(10, summary.userId());
        assertEquals(new BigDecimal("250.0000"), summary.availableBalance());

        ArgumentCaptor<TopUp> topUpCaptor = ArgumentCaptor.forClass(TopUp.class);
        verify(topUpRepository).save(topUpCaptor.capture());
        assertEquals(1, topUpCaptor.getValue().getWalletId());
        assertEquals(99, topUpCaptor.getValue().getAgentId());
        assertEquals(TopUpMethod.AGENT_CASH, topUpCaptor.getValue().getMethod());
    }

    @Test
    void shouldRejectTopUpWithMoreThanTwoDecimalPlaces() {
        TopUpRequest request = new TopUpRequest(
                new BigDecimal("100.123"), TopUpMethod.SIMULATED_CARD, null
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> walletService.topUp(10, request)
        );
    }

    @Test
    void shouldHoldFundsWhenAvailableBalanceIsSufficient() {
        Wallet wallet = new Wallet();
        wallet.setWalletId(1);
        wallet.setUserId(10);

        when(paymentReferenceResolver.resolveByReference("PAY-55"))
                .thenReturn(new PaymentRefInfo(55L, 10, 1));
        when(walletRepository.findByUserIdForUpdate(10)).thenReturn(Optional.of(wallet));
        when(ledgerEntryRepository.existsByPostingKey("HOLD:PAYMENT:55")).thenReturn(false);
        when(ledgerEntryRepository.calculateAvailableBalance(1))
                .thenReturn(new BigDecimal("500.0000"));

        walletService.holdFunds(10L, new BigDecimal("352.50"), "PAY-55");

        ArgumentCaptor<LedgerEntry> captor = ArgumentCaptor.forClass(LedgerEntry.class);
        verify(ledgerEntryRepository).save(captor.capture());
        assertEquals(LedgerEntryType.HOLD, captor.getValue().getEntryType());
        assertEquals(new BigDecimal("-352.50"), captor.getValue().getAvailableDelta());
        assertEquals(new BigDecimal("352.50"), captor.getValue().getHeldDelta());
        assertEquals("HOLD:PAYMENT:55", captor.getValue().getPostingKey());
    }

    @Test
    void shouldThrowInsufficientFundsWhenAvailableBalanceIsTooLow() {
        Wallet wallet = new Wallet();
        wallet.setWalletId(1);
        wallet.setUserId(10);

        when(paymentReferenceResolver.resolveByReference("PAY-56"))
                .thenReturn(new PaymentRefInfo(56L, 10, 1));
        when(walletRepository.findByUserIdForUpdate(10)).thenReturn(Optional.of(wallet));
        when(ledgerEntryRepository.existsByPostingKey("HOLD:PAYMENT:56")).thenReturn(false);
        when(ledgerEntryRepository.calculateAvailableBalance(1))
                .thenReturn(new BigDecimal("100.0000"));

        assertThrows(
                InsufficientFundsException.class,
                () -> walletService.holdFunds(10L, new BigDecimal("352.50"), "PAY-56")
        );
    }

    @Test
    void shouldCaptureHeldFundsOnPaymentCompletion() {
        Wallet wallet = new Wallet();
        wallet.setWalletId(1);
        wallet.setUserId(10);

        when(paymentReferenceResolver.resolveByReference("PAY-55"))
                .thenReturn(new PaymentRefInfo(55L, 10, 1));
        when(walletRepository.findByUserIdForUpdate(10)).thenReturn(Optional.of(wallet));
        when(ledgerEntryRepository.existsByPostingKey("CHARGE:PAYMENT:55")).thenReturn(false);
        when(ledgerEntryRepository.calculatePaymentHeldBalance(1, 55L))
                .thenReturn(new BigDecimal("352.5000"));

        walletService.captureHold("PAY-55");

        ArgumentCaptor<LedgerEntry> captor = ArgumentCaptor.forClass(LedgerEntry.class);
        verify(ledgerEntryRepository).save(captor.capture());
        assertEquals(LedgerEntryType.CHARGE, captor.getValue().getEntryType());
        assertEquals(BigDecimal.ZERO, captor.getValue().getAvailableDelta());
        assertEquals(new BigDecimal("-352.5000"), captor.getValue().getHeldDelta());
    }

    @Test
    void shouldReleaseHeldFundsBackToAvailableOnFailure() {
        Wallet wallet = new Wallet();
        wallet.setWalletId(1);
        wallet.setUserId(10);

        when(paymentReferenceResolver.resolveByReference("PAY-55"))
                .thenReturn(new PaymentRefInfo(55L, 10, 1));
        when(walletRepository.findByUserIdForUpdate(10)).thenReturn(Optional.of(wallet));
        when(ledgerEntryRepository.existsByPostingKey("RELEASE:PAYMENT:55")).thenReturn(false);
        when(ledgerEntryRepository.calculatePaymentHeldBalance(1, 55L))
                .thenReturn(new BigDecimal("352.5000"));

        walletService.releaseHold("PAY-55");

        ArgumentCaptor<LedgerEntry> captor = ArgumentCaptor.forClass(LedgerEntry.class);
        verify(ledgerEntryRepository).save(captor.capture());
        assertEquals(LedgerEntryType.HOLD_RELEASE, captor.getValue().getEntryType());
        assertEquals(new BigDecimal("352.5000"), captor.getValue().getAvailableDelta());
        assertEquals(new BigDecimal("-352.5000"), captor.getValue().getHeldDelta());
    }

    @Test
    void shouldThrowNoActiveHoldExceptionWhenHoldIsMissing() {
        Wallet wallet = new Wallet();
        wallet.setWalletId(1);
        wallet.setUserId(10);

        when(paymentReferenceResolver.resolveByReference("PAY-55"))
                .thenReturn(new PaymentRefInfo(55L, 10, 1));
        when(walletRepository.findByUserIdForUpdate(10)).thenReturn(Optional.of(wallet));
        when(ledgerEntryRepository.existsByPostingKey("RELEASE:PAYMENT:55")).thenReturn(false);
        when(ledgerEntryRepository.calculatePaymentHeldBalance(1, 55L))
                .thenReturn(BigDecimal.ZERO);

        assertThrows(
                NoActiveHoldException.class,
                () -> walletService.releaseHold("PAY-55")
        );
    }

    @Test
    void shouldCreditCommissionToAgentWallet() {
        Wallet agentWallet = new Wallet();
        agentWallet.setWalletId(7);
        agentWallet.setUserId(99);
        agentWallet.setWalletType("AGENT");

        when(paymentReferenceResolver.resolveByReference("PAY-55"))
                .thenReturn(new PaymentRefInfo(55L, 10, 1));
        when(walletRepository.findByUserIdForUpdate(99)).thenReturn(Optional.of(agentWallet));
        when(ledgerEntryRepository.existsByPostingKey("COMMISSION:PAYMENT:55:AGENT:99"))
                .thenReturn(false);

        walletService.creditCommission(99L, new BigDecimal("1.00"), "PAY-55");

        ArgumentCaptor<LedgerEntry> captor = ArgumentCaptor.forClass(LedgerEntry.class);
        verify(ledgerEntryRepository).save(captor.capture());
        assertEquals(LedgerEntryType.COMMISSION, captor.getValue().getEntryType());
        assertEquals(7, captor.getValue().getWalletId());
        assertEquals(new BigDecimal("1.00"), captor.getValue().getAvailableDelta());
        assertEquals(BigDecimal.ZERO, captor.getValue().getHeldDelta());
    }
}