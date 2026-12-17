package com.paylink.paylink_backend.payment;

import com.paylink.paylink_backend.auth.AuthResponse;
import com.paylink.paylink_backend.auth.AuthService;
import com.paylink.paylink_backend.auth.RegisterRequest;
import com.paylink.paylink_backend.common.entity.Payment;
import com.paylink.paylink_backend.common.entity.TopUpMethod;
import com.paylink.paylink_backend.common.entity.User;
import com.paylink.paylink_backend.common.repository.UserRepository;
import com.paylink.paylink_backend.integration.BillerGateway;
import com.paylink.paylink_backend.integration.BillerPayResponse;
import com.paylink.paylink_backend.payment.repository.BillerQueryInfo;
import com.paylink.paylink_backend.payment.repository.PaymentRepository;
import com.paylink.paylink_backend.payment.service.UnknownPaymentRetryWorker;
import com.paylink.paylink_backend.wallet.TopUpRequest;
import com.paylink.paylink_backend.wallet.WalletService;
import com.paylink.paylink_backend.wallet.WalletSummaryResponse;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.math.BigDecimal;
import java.sql.PreparedStatement;
import java.sql.Statement;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@SpringBootTest(properties = {
        "payment.retry.poll-ms=3600000",
        "payment.retry.initial-delay-ms=3600000"
})
class UnknownPaymentRetryIntegrationTest {

    @Autowired
    private AuthService authService;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private WalletService walletService;

    @Autowired
    private PaymentRepository paymentRepository;

    @Autowired
    private UnknownPaymentRetryWorker worker;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @MockitoBean
    private BillerGateway billerGateway;

    @Test
    void retryUnknownPayment_whenBillerReturnsSuccess_completesIdempotentlyOnSecondRun() {
        Integer userId = createTestCustomer();
        WalletSummaryResponse initialWallet = walletService.topUp(
                userId,
                new TopUpRequest(new BigDecimal("500.00"), TopUpMethod.SIMULATED_CARD, null)
        );
        Integer walletId = initialWallet.walletId();

        BigDecimal amount = new BigDecimal("200.00");
        CreatedPayment created = createUnknownPaymentWithPastNextAction(userId, walletId, amount);
        walletService.holdFunds(userId.longValue(), amount, created.paymentReference());

        BillerQueryInfo queryInfo = paymentRepository.findQueryInfo(created.paymentId()).orElseThrow();
        BillerPayResponse successResponse = mock(BillerPayResponse.class);
        when(successResponse.status()).thenReturn("SUCCESS");
        when(successResponse.billerReference()).thenReturn("BILLER-REF-IT-1");
        when(billerGateway.queryStatus(queryInfo.billerCode(), created.paymentReference()))
                .thenReturn(successResponse);

        // Run worker twice to verify idempotency
        worker.retryUnknownPayments();
        worker.retryUnknownPayments();

        Payment updated = paymentRepository.findById(created.paymentId()).orElseThrow();
        assertEquals("Completed", updated.getStatus());
        assertEquals("BILLER-REF-IT-1", updated.getBillerReference());
        assertNull(updated.getNextActionAt());

        Integer historyCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM payment_status_history WHERE payment_id = ?",
                Integer.class,
                created.paymentId()
        );
        assertEquals(1, historyCount);

        Integer outboxCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM outbox_event WHERE payment_id = ?",
                Integer.class,
                created.paymentId()
        );
        assertEquals(1, outboxCount);

        WalletSummaryResponse finalWallet = walletService.getWalletSummary(userId);
        assertEquals(0, BigDecimal.ZERO.compareTo(finalWallet.heldBalance()));
        assertEquals(0, new BigDecimal("300.00").compareTo(finalWallet.availableBalance()));

        verify(billerGateway, times(1)).queryStatus(queryInfo.billerCode(), created.paymentReference());
    }

    @Test
    void retryUnknownPayment_whenBillerReturnsFailed_refundsAndReleasesHoldBackToAvailable() {
        Integer userId = createTestCustomer();
        WalletSummaryResponse initialWallet = walletService.topUp(
                userId,
                new TopUpRequest(new BigDecimal("500.00"), TopUpMethod.SIMULATED_CARD, null)
        );
        Integer walletId = initialWallet.walletId();

        BigDecimal amount = new BigDecimal("200.00");
        CreatedPayment created = createUnknownPaymentWithPastNextAction(userId, walletId, amount);
        walletService.holdFunds(userId.longValue(), amount, created.paymentReference());

        BillerQueryInfo queryInfo = paymentRepository.findQueryInfo(created.paymentId()).orElseThrow();
        BillerPayResponse failedResponse = mock(BillerPayResponse.class);
        when(failedResponse.status()).thenReturn("FAILED");
        when(billerGateway.queryStatus(queryInfo.billerCode(), created.paymentReference()))
                .thenReturn(failedResponse);

        worker.retryUnknownPayments();

        Payment updated = paymentRepository.findById(created.paymentId()).orElseThrow();
        assertEquals("Refunded", updated.getStatus());
        assertEquals("BILLER_REFUSED", updated.getFailureCode());
        assertNull(updated.getNextActionAt());

        Integer historyCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM payment_status_history WHERE payment_id = ?",
                Integer.class,
                created.paymentId()
        );
        assertEquals(2, historyCount);

        Integer outboxCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM outbox_event WHERE payment_id = ?",
                Integer.class,
                created.paymentId()
        );
        assertEquals(1, outboxCount);

        WalletSummaryResponse finalWallet = walletService.getWalletSummary(userId);
        assertEquals(0, BigDecimal.ZERO.compareTo(finalWallet.heldBalance()));
        assertEquals(0, new BigDecimal("500.00").compareTo(finalWallet.availableBalance()));
    }

    private Integer createTestCustomer() {
        String uniqueSuffix = UUID.randomUUID().toString().substring(0, 8);
        String email = "retry-it-" + uniqueSuffix + "@paylink.eg";
        String phone = String.format("010%08d", Math.abs(uniqueSuffix.hashCode() % 100000000));

        AuthResponse auth = authService.register(
                new RegisterRequest("Retry Test User", email, phone, "secret123")
        );
        User user = userRepository.findByEmail(auth.email()).orElseThrow();
        return user.getUserId();
    }

    private CreatedPayment createUnknownPaymentWithPastNextAction(Integer userId, Integer walletId, BigDecimal amount) {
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
                            + "fee_amount, status, retry_count) "
                            + "VALUES (?, ?, ?, ?, ?, ?, 0.0000, 'Unknown', 0)",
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

        long paymentId = Objects.requireNonNull(keyHolder.getKey()).longValue();
        Payment payment = paymentRepository.findById(paymentId).orElseThrow();
        payment.setNextActionAt(Instant.now().minusSeconds(60));
        paymentRepository.save(payment);

        return new CreatedPayment(paymentId, ref);
    }

    private record CreatedPayment(long paymentId, String paymentReference) {
    }
}