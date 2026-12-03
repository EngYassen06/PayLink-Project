package com.paylink.paylink_backend.wallet;
import org.springframework.transaction.UnexpectedRollbackException;
import com.paylink.paylink_backend.auth.AuthResponse;
import com.paylink.paylink_backend.auth.AuthService;
import com.paylink.paylink_backend.auth.RegisterRequest;
import com.paylink.paylink_backend.common.entity.TopUpMethod;
import com.paylink.paylink_backend.common.entity.User;
import com.paylink.paylink_backend.common.exception.InsufficientFundsException;
import com.paylink.paylink_backend.common.exception.NoActiveHoldException;
import com.paylink.paylink_backend.common.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.transaction.support.TransactionTemplate;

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

    @Autowired
    private TransactionTemplate transactionTemplate;

    @Test
    void shouldAllowOnlyOneHoldAfterPriorSelectInTransactionUnderReadCommitted()
            throws InterruptedException, ExecutionException, TimeoutException {
        Integer userId = createTestCustomer();
        WalletSummaryResponse initialWallet = walletService.topUp(
                userId,
                new TopUpRequest(new BigDecimal("500.00"), TopUpMethod.SIMULATED_CARD, null)
        );
        Integer walletId = initialWallet.walletId();

        int threads = 2;
        String[] paymentRefs = new String[threads];
        for (int i = 0; i < threads; i++) {
            paymentRefs[i] = createPaymentRecord(userId, walletId, new BigDecimal("400.00"));
        }

        ExecutorService executor = Executors.newFixedThreadPool(threads);
        CountDownLatch selectCompletedLatch = new CountDownLatch(threads);
        CountDownLatch startHoldLatch = new CountDownLatch(1);
        AtomicInteger successCount = new AtomicInteger(0);
        AtomicInteger insufficientCount = new AtomicInteger(0);
        List<Future<?>> futures = new ArrayList<>();

        for (int i = 0; i < threads; i++) {
            final String paymentRef = paymentRefs[i];
            futures.add(executor.submit(() -> {
                try {
                    transactionTemplate.executeWithoutResult(status -> {
                        jdbcTemplate.queryForObject(
                                "SELECT COUNT(*) FROM biller_service",
                                Integer.class
                        );
                        selectCompletedLatch.countDown();
                        try {
                            startHoldLatch.await();
                            walletService.holdFunds(
                                    userId.longValue(), new BigDecimal("400.00"), paymentRef
                            );
                            successCount.incrementAndGet();
                        } catch (InsufficientFundsException ex) {
                            insufficientCount.incrementAndGet();
                        } catch (InterruptedException ex) {
                            Thread.currentThread().interrupt();
                        }
                    });
                } catch (UnexpectedRollbackException ignored) {
                    // Inner holdFunds marks shared transaction rollback-only on failure
                }
            }));
        }

        assertTrue(selectCompletedLatch.await(5, TimeUnit.SECONDS));
        startHoldLatch.countDown();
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
    void shouldThrowNoActiveHoldWhenReleasingAlreadyCapturedPayment() {
        Integer userId = createTestCustomer();
        WalletSummaryResponse initialWallet = walletService.topUp(
                userId,
                new TopUpRequest(new BigDecimal("1000.00"), TopUpMethod.SIMULATED_CARD, null)
        );
        Integer walletId = initialWallet.walletId();

        String paymentRef1 = createPaymentRecord(userId, walletId, new BigDecimal("400.00"));
        String paymentRef2 = createPaymentRecord(userId, walletId, new BigDecimal("400.00"));

        walletService.holdFunds(userId.longValue(), new BigDecimal("400.00"), paymentRef1);
        walletService.holdFunds(userId.longValue(), new BigDecimal("400.00"), paymentRef2);

        walletService.captureHold(paymentRef1);

        assertThrows(
                NoActiveHoldException.class,
                () -> walletService.releaseHold(paymentRef1)
        );

        WalletSummaryResponse finalWallet = walletService.getWalletSummary(userId);
        assertEquals(0, new BigDecimal("200.00").compareTo(finalWallet.availableBalance()));
        assertEquals(0, new BigDecimal("400.00").compareTo(finalWallet.heldBalance()));
    }

    @Test
    void shouldCreditCustomerWalletNotAgentWalletOnAgentCashTopUp() {
        Integer customerId = createTestCustomer();
        Integer agentId = createTestAgent();

        WalletSummaryResponse customerSummary = walletService.agentCashTopUp(
                agentId, customerId, new BigDecimal("300.00")
        );
        WalletSummaryResponse agentSummary = walletService.getWalletSummary(agentId);

        assertEquals(0, new BigDecimal("300.00").compareTo(customerSummary.availableBalance()));
        assertEquals(0, BigDecimal.ZERO.compareTo(agentSummary.availableBalance()));
    }

    private Integer createTestCustomer() {
        String uniqueSuffix = UUID.randomUUID().toString().substring(0, 8);
        String email = "concurrent-" + uniqueSuffix + "@paylink.eg";
        String phone = String.format("010%08d", Math.abs(uniqueSuffix.hashCode() % 100000000));

        AuthResponse auth = authService.register(
                new RegisterRequest("Test User", email, phone, "secret123")
        );
        User user = userRepository.findByEmail(auth.email()).orElseThrow();
        return user.getUserId();
    }

    private Integer createTestAgent() {
        String uniqueSuffix = UUID.randomUUID().toString().substring(0, 8);
        String email = "agent-" + uniqueSuffix + "@paylink.eg";
        String phone = String.format("011%08d", Math.abs(uniqueSuffix.hashCode() % 100000000));

        KeyHolder userKey = new GeneratedKeyHolder();
        jdbcTemplate.update(connection -> {
            PreparedStatement ps = connection.prepareStatement(
                    "INSERT INTO users (full_name, phone, email, password_hash, role, "
                            + "verification_level) VALUES ('Test Agent', ?, ?, 'hash', 'AGENT', NULL)",
                    Statement.RETURN_GENERATED_KEYS
            );
            ps.setString(1, phone);
            ps.setString(2, email);
            return ps;
        }, userKey);
        int agentUserId = Objects.requireNonNull(userKey.getKey()).intValue();

        jdbcTemplate.update(
                "INSERT INTO wallet (user_id, wallet_type, currency) VALUES (?, 'AGENT', 'EGP')",
                agentUserId
        );
        return agentUserId;
    }

    private String createPaymentRecord(Integer userId, Integer walletId, BigDecimal amount) {
        Integer serviceId = jdbcTemplate.queryForObject(
                "SELECT service_id FROM biller_service LIMIT 1",
                Integer.class
        );
        String ref = "PAY-" + UUID.randomUUID().toString().replace("-", "").substring(0, 16);
        String idemKey = "IDEM-" + UUID.randomUUID();

        jdbcTemplate.update(
                "INSERT INTO payment (customer_id, wallet_id, service_id, "
                        + "payment_reference, idempotency_key, bill_amount, "
                        + "fee_amount, status) "
                        + "VALUES (?, ?, ?, ?, ?, ?, 0.0000, 'Initiated')",
                userId,
                walletId,
                Objects.requireNonNull(serviceId),
                ref,
                idemKey,
                amount
        );

        return ref;
    }
}