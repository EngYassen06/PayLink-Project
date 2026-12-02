package com.paylink.paylink_backend.wallet;

import com.paylink.paylink_backend.auth.AuthResponse;
import com.paylink.paylink_backend.auth.AuthService;
import com.paylink.paylink_backend.auth.RegisterRequest;
import com.paylink.paylink_backend.common.entity.TopUpMethod;
import com.paylink.paylink_backend.common.entity.User;
import com.paylink.paylink_backend.common.exception.InsufficientFundsException;
import com.paylink.paylink_backend.common.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.math.BigDecimal;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;

@SpringBootTest
class WalletConcurrencyIT {

    @Autowired
    private AuthService authService;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private WalletService walletService;

    @Test
    void shouldAllowOnlyOneHoldWhenTwoConcurrentRequestsExceedBalance()
            throws InterruptedException {
        String uniqueSuffix = UUID.randomUUID().toString().substring(0, 8);
        String email = "concurrent-" + uniqueSuffix + "@paylink.eg";
        String phone = "010" + Math.abs(uniqueSuffix.hashCode() % 100000000);

        AuthResponse auth = authService.register(
                new RegisterRequest("Test User", email, phone, "secret123")
        );
        User user = userRepository.findByEmail(auth.email()).orElseThrow();
        Integer userId = user.getUserId();

        walletService.topUp(
                userId,
                new TopUpRequest(new BigDecimal("500.00"), TopUpMethod.SIMULATED_CARD, null)
        );

        int threads = 2;
        ExecutorService executor = Executors.newFixedThreadPool(threads);
        CountDownLatch readyLatch = new CountDownLatch(threads);
        CountDownLatch startLatch = new CountDownLatch(1);

        AtomicInteger successCount = new AtomicInteger(0);
        AtomicInteger insufficientCount = new AtomicInteger(0);

        long basePaymentId = System.nanoTime();
        for (int i = 0; i < threads; i++) {
            final long paymentId = basePaymentId + i;
            executor.submit(() -> {
                readyLatch.countDown();
                try {
                    startLatch.await();
                    walletService.holdFunds(
                            userId.longValue(), paymentId, new BigDecimal("400.00")
                    );
                    successCount.incrementAndGet();
                } catch (InsufficientFundsException ex) {
                    insufficientCount.incrementAndGet();
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                }
            });
        }

        readyLatch.await();
        startLatch.countDown();
        executor.shutdown();
        while (!executor.isTerminated()) {
            Thread.sleep(50);
        }

        assertEquals(1, successCount.get());
        assertEquals(1, insufficientCount.get());

        WalletSummaryResponse finalWallet = walletService.getWalletSummary(userId);
        assertEquals(0, new BigDecimal("100.00").compareTo(finalWallet.availableBalance()));
        assertEquals(0, new BigDecimal("400.00").compareTo(finalWallet.heldBalance()));
    }
}