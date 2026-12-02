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
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;

import java.math.BigDecimal;
import java.sql.PreparedStatement;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest
class WalletConcurrencyIT {

    @Autowired
    private AuthService authService;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private WalletService walletService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void shouldAllowOnlyOneHoldWhenTwoConcurrentRequestsExceedBalance()
            throws InterruptedException, ExecutionException, TimeoutException {
        Integer userId = createTestUser();
        WalletSummaryResponse initialWallet = walletService.topUp(
                userId,
                new TopUpRequest(new BigDecimal("500.00"), TopUpMethod.SIMULATED_CARD, null)
        );
        Integer walletId = initialWallet.walletId();

        int threads = 2;
        long[] paymentIds = new long[threads];
        for (int i = 0; i < threads; i++) {
            paymentIds[i] = createPaymentRecord(userId, walletId, new BigDecimal("400.00"));
        }

        ExecutorService executor = Executors.newFixedThreadPool(threads);
        CountDownLatch readyLatch = new CountDownLatch(threads);
        CountDownLatch startLatch = new CountDownLatch(1);
        AtomicInteger successCount = new AtomicInteger(0);
        AtomicInteger insufficientCount = new AtomicInteger(0);
        List<Future<?>> futures = new ArrayList<>();

        for (int i = 0; i < threads; i++) {
            final long paymentId = paymentIds[i];
            futures.add(executor.submit(() -> {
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
            }));
        }

        assertTrue(readyLatch.await(5, TimeUnit.SECONDS));
        startLatch.countDown();
        executor.shutdown();
        assertTrue(
                executor.awaitTermination(15, TimeUnit.SECONDS),
                "Concurrent hold tasks did not terminate within timeout"
        );

        for (Future<?> future : futures) {
            future.get(5, TimeUnit.SECONDS);
        }

        assertEquals(1, successCount.get());
        assertEquals(1, insufficientCount.get());

        WalletSummaryResponse finalWallet = walletService.getWalletSummary(userId);
        assertEquals(0, new BigDecimal("100.00").compareTo(finalWallet.availableBalance()));
        assertEquals(0, new BigDecimal("400.00").compareTo(finalWallet.heldBalance()));
    }

    @Test
    void shouldNotReleaseCapturedPaymentUsingAnotherPaymentsHeldFunds() {
        Integer userId = createTestUser();
        WalletSummaryResponse initialWallet = walletService.topUp(
                userId,
                new TopUpRequest(new BigDecimal("1000.00"), TopUpMethod.SIMULATED_CARD, null)
        );
        Integer walletId = initialWallet.walletId();

        long payment1 = createPaymentRecord(userId, walletId, new BigDecimal("400.00"));
        long payment2 = createPaymentRecord(userId, walletId, new BigDecimal("400.00"));

        walletService.holdFunds(userId.longValue(), payment1, new BigDecimal("400.00"));
        walletService.holdFunds(userId.longValue(), payment2, new BigDecimal("400.00"));
        walletService.captureFunds(userId.longValue(), payment1, new BigDecimal("400.00"));

        assertThrows(
                InsufficientFundsException.class,
                () -> walletService.releaseFunds(
                        userId.longValue(), payment1, new BigDecimal("400.00")
                )
        );

        WalletSummaryResponse finalWallet = walletService.getWalletSummary(userId);
        assertEquals(0, new BigDecimal("200.00").compareTo(finalWallet.availableBalance()));
        assertEquals(0, new BigDecimal("400.00").compareTo(finalWallet.heldBalance()));
    }

    private Integer createTestUser() {
        String uniqueSuffix = UUID.randomUUID().toString().substring(0, 8);
        String email = "concurrent-" + uniqueSuffix + "@paylink.eg";
        String phone = String.format("010%08d", Math.abs(uniqueSuffix.hashCode() % 100000000));

        AuthResponse auth = authService.register(
                new RegisterRequest("Test User", email, phone, "secret123")
        );
        User user = userRepository.findByEmail(auth.email()).orElseThrow();
        return user.getUserId();
    }

    private long createPaymentRecord(Integer userId, Integer walletId, BigDecimal amount) {
        Integer serviceId = jdbcTemplate.queryForObject(
                "SELECT service_id FROM biller_service LIMIT 1",
                Integer.class
        );
        String ref = "PAY-" + UUID.randomUUID().toString().replace("-", "").substring(0, 16);
        String idemKey = "IDEM-" + UUID.randomUUID();

        KeyHolder keyHolder = new GeneratedKeyHolder();
        jdbcTemplate.update(connection -> {
            PreparedStatement ps = connection.prepareStatement(
                    "INSERT INTO payment (customer_id, wallet_id, service_id, "
                            + "payment_reference, idempotency_key, bill_amount, "
                            + "fee_amount, status) "
                            + "VALUES (?, ?, ?, ?, ?, ?, 0.0000, 'Initiated')",
                    Statement.RETURN_GENERATED_KEYS
            );
            ps.setInt(1, userId);
            ps.setInt(2, walletId);
            ps.setInt(3, Objects.requireNonNull(serviceId));
            ps.setString(4, ref);
            ps.setString(5, idemKey);
            ps.setBigDecimal(6, amount);
            return ps;
        }, keyHolder);

        return Objects.requireNonNull(keyHolder.getKey()).longValue();
    }
}