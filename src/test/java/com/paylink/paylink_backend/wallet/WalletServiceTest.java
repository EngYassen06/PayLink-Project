package com.paylink.paylink_backend.wallet;

import com.paylink.paylink_backend.common.entity.LedgerEntry;
import com.paylink.paylink_backend.common.entity.LedgerEntryType;
import com.paylink.paylink_backend.common.entity.TopUp;
import com.paylink.paylink_backend.common.entity.TopUpMethod;
import com.paylink.paylink_backend.common.entity.Wallet;
import com.paylink.paylink_backend.common.exception.InsufficientFundsException;
import com.paylink.paylink_backend.common.repository.LedgerEntryRepository;
import com.paylink.paylink_backend.common.repository.TopUpRepository;
import com.paylink.paylink_backend.common.repository.WalletRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.access.AccessDeniedException;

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

    private WalletServiceImpl walletService;

    @BeforeEach
    void setUp() {
        walletService = new WalletServiceImpl(
                walletRepository, ledgerEntryRepository, topUpRepository
        );
    }

    @Test
    void shouldTopUpWalletAndCreatePositiveLedgerEntry() {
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
        assertEquals(BigDecimal.ZERO, entryCaptor.getValue().getHeldDelta());
    }

    @Test
    void shouldAllowAgentCashTopUpWhenAuthenticatedAgentMatchesAgentId() {
        Wallet wallet = new Wallet();
        wallet.setWalletId(1);
        wallet.setUserId(10);
        wallet.setCurrency("EGP");

        when(walletRepository.findByUserIdForUpdate(10)).thenReturn(Optional.of(wallet));
        when(topUpRepository.save(any(TopUp.class))).thenAnswer(inv -> {
            TopUp t = inv.getArgument(0);
            t.setTopUpId(101L);
            return t;
        });
        when(ledgerEntryRepository.calculateAvailableBalance(1))
                .thenReturn(new BigDecimal("250.0000"));
        when(ledgerEntryRepository.calculateHeldBalance(1))
                .thenReturn(BigDecimal.ZERO);

        TopUpRequest request = new TopUpRequest(
                new BigDecimal("250.00"), TopUpMethod.AGENT_CASH, 10
        );
        WalletSummaryResponse summary = walletService.topUp(10, true, request);

        assertEquals(new BigDecimal("250.0000"), summary.availableBalance());
    }

    @Test
    void shouldRejectAgentCashTopUpForNonAgentOrMismatchedAgentId() {
        TopUpRequest request = new TopUpRequest(
                new BigDecimal("250.00"), TopUpMethod.AGENT_CASH, 10
        );

        assertThrows(
                AccessDeniedException.class,
                () -> walletService.topUp(10, false, request)
        );
        assertThrows(
                AccessDeniedException.class,
                () -> walletService.topUp(99, true, request)
        );
    }

    @Test
    void shouldRejectTopUpWithMoreThanTwoDecimalPlaces() {
        TopUpRequest request = new TopUpRequest(
                new BigDecimal("100.123"), TopUpMethod.SIMULATED_CARD, null
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> walletService.topUp(10, false, request)
        );
    }

    @Test
    void shouldHoldFundsWhenAvailableBalanceIsSufficient() {
        Wallet wallet = new Wallet();
        wallet.setWalletId(1);
        wallet.setUserId(10);

        when(walletRepository.findByUserIdForUpdate(10)).thenReturn(Optional.of(wallet));
        when(ledgerEntryRepository.existsByPostingKey("HOLD:PAYMENT:55")).thenReturn(false);
        when(ledgerEntryRepository.calculateAvailableBalance(1))
                .thenReturn(new BigDecimal("500.0000"));

        walletService.holdFunds(10L, 55L, new BigDecimal("352.50"));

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

        when(walletRepository.findByUserIdForUpdate(10)).thenReturn(Optional.of(wallet));
        when(ledgerEntryRepository.existsByPostingKey("HOLD:PAYMENT:56")).thenReturn(false);
        when(ledgerEntryRepository.calculateAvailableBalance(1))
                .thenReturn(new BigDecimal("100.0000"));

        assertThrows(
                InsufficientFundsException.class,
                () -> walletService.holdFunds(10L, 56L, new BigDecimal("352.50"))
        );
    }

    @Test
    void shouldCaptureHeldFundsOnPaymentCompletion() {
        Wallet wallet = new Wallet();
        wallet.setWalletId(1);
        wallet.setUserId(10);

        when(walletRepository.findByUserIdForUpdate(10)).thenReturn(Optional.of(wallet));
        when(ledgerEntryRepository.existsByPostingKey("CHARGE:PAYMENT:55")).thenReturn(false);
        when(ledgerEntryRepository.calculatePaymentHeldBalance(1, 55L))
                .thenReturn(new BigDecimal("352.5000"));

        walletService.captureFunds(10L, 55L, new BigDecimal("352.50"));

        ArgumentCaptor<LedgerEntry> captor = ArgumentCaptor.forClass(LedgerEntry.class);
        verify(ledgerEntryRepository).save(captor.capture());
        assertEquals(LedgerEntryType.CHARGE, captor.getValue().getEntryType());
        assertEquals(BigDecimal.ZERO, captor.getValue().getAvailableDelta());
        assertEquals(new BigDecimal("-352.50"), captor.getValue().getHeldDelta());
    }

    @Test
    void shouldReleaseHeldFundsBackToAvailableOnFailure() {
        Wallet wallet = new Wallet();
        wallet.setWalletId(1);
        wallet.setUserId(10);

        when(walletRepository.findByUserIdForUpdate(10)).thenReturn(Optional.of(wallet));
        when(ledgerEntryRepository.existsByPostingKey("RELEASE:PAYMENT:55")).thenReturn(false);
        when(ledgerEntryRepository.calculatePaymentHeldBalance(1, 55L))
                .thenReturn(new BigDecimal("352.5000"));

        walletService.releaseFunds(10L, 55L, new BigDecimal("352.50"));

        ArgumentCaptor<LedgerEntry> captor = ArgumentCaptor.forClass(LedgerEntry.class);
        verify(ledgerEntryRepository).save(captor.capture());
        assertEquals(LedgerEntryType.HOLD_RELEASE, captor.getValue().getEntryType());
        assertEquals(new BigDecimal("352.50"), captor.getValue().getAvailableDelta());
        assertEquals(new BigDecimal("-352.50"), captor.getValue().getHeldDelta());
    }

    @Test
    void shouldRejectReleaseWhenPaymentHasNoActiveHold() {
        Wallet wallet = new Wallet();
        wallet.setWalletId(1);
        wallet.setUserId(10);

        when(walletRepository.findByUserIdForUpdate(10)).thenReturn(Optional.of(wallet));
        when(ledgerEntryRepository.existsByPostingKey("RELEASE:PAYMENT:55")).thenReturn(false);
        when(ledgerEntryRepository.calculatePaymentHeldBalance(1, 55L))
                .thenReturn(BigDecimal.ZERO);

        assertThrows(
                InsufficientFundsException.class,
                () -> walletService.releaseFunds(10L, 55L, new BigDecimal("352.50"))
        );
    }
}