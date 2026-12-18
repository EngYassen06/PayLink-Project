package com.paylink.paylink_backend.payment;

import com.paylink.paylink_backend.auth.AuthResponse;
import com.paylink.paylink_backend.auth.AuthService;
import com.paylink.paylink_backend.auth.RegisterRequest;
import com.paylink.paylink_backend.common.entity.Payment;
import com.paylink.paylink_backend.common.entity.TopUpMethod;
import com.paylink.paylink_backend.common.entity.User;
import com.paylink.paylink_backend.common.repository.UserRepository;
import com.paylink.paylink_backend.fraud.service.FraudService;
import com.paylink.paylink_backend.integration.BillerAdapter;
import com.paylink.paylink_backend.integration.BillerGateway;
import com.paylink.paylink_backend.payment.dtos.PaymentRequest;
import com.paylink.paylink_backend.payment.dtos.PaymentResponse;
import com.paylink.paylink_backend.payment.repository.BillerQueryInfo;
import com.paylink.paylink_backend.payment.repository.PaymentRepository;
import com.paylink.paylink_backend.payment.service.PaymentService;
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
import org.mockito.ArgumentCaptor;

import java.math.BigDecimal;
import java.sql.PreparedStatement;
import java.sql.Statement;
import java.time.Instant;
import java.util.Map;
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
    private PaymentService paymentService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @MockitoBean
    private BillerGateway billerGateway;

    @MockitoBean
    private FraudService fraudService;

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
        BillerAdapter.BillerPayResponse successResponse = mock(BillerAdapter.BillerPayResponse.class);
        when(successResponse.status()).thenReturn("SUCCESS");
        when(successResponse.billerReference()).thenReturn(created.paymentReference());
        when(successResponse.amount()).thenReturn(amount);
        when(successResponse.customerReference()).thenReturn("MTR-IT");
        when(successResponse.currency()).thenReturn("EGP");
        when(billerGateway.queryStatus(queryInfo.billerCode(), created.paymentReference()))
                .thenReturn(successResponse);

        // Run worker twice to verify idempotency
        worker.retryUnknownPayments();
        worker.retryUnknownPayments();

        Payment updated = paymentRepository.findById(created.paymentId()).orElseThrow();
        assertEquals("Completed", updated.getStatus());
        assertEquals(created.paymentReference(), updated.getBillerReference());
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

        verify(billerGateway, atLeastOnce())
                .queryStatus(queryInfo.billerCode(), created.paymentReference());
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
        BillerAdapter.BillerPayResponse failedResponse = mock(BillerAdapter.BillerPayResponse.class);
        when(failedResponse.status()).thenReturn("FAILED");
        when(failedResponse.billerReference()).thenReturn(created.paymentReference());
        when(failedResponse.amount()).thenReturn(amount);
        when(failedResponse.customerReference()).thenReturn("MTR-IT");
        when(failedResponse.currency()).thenReturn("EGP");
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

    @Test
    void aquaCoPaymentUsesBillIdFromFlywaySeedAndDispatches() {
        Integer userId = createTestCustomer();
        User customer = userRepository.findById(userId).orElseThrow();
        walletService.topUp(
                userId,
                new TopUpRequest(new BigDecimal("500.00"), TopUpMethod.SIMULATED_CARD, null)
        );

        Integer serviceId = jdbcTemplate.queryForObject(
                "SELECT service_id FROM biller_service WHERE code = 'WATER_BILL'",
                Integer.class
        );
        Integer billIdFieldId = jdbcTemplate.queryForObject(
                "SELECT f.field_id FROM service_input_field f "
                        + "JOIN biller_service s ON s.service_id = f.service_id "
                        + "JOIN biller b ON b.biller_id = s.biller_id "
                        + "WHERE b.code = 'AQUACO' AND s.code = 'WATER_BILL' "
                        + "AND f.field_key = 'billId' AND f.is_required = 1 AND f.is_active = 1",
                Integer.class
        );
        when(billerGateway.pay(any())).thenAnswer(invocation -> {
            BillerAdapter.BillerPayRequest request = invocation.getArgument(0);
            return new BillerAdapter.BillerPayResponse(
                    "SUCCESS",
                    request.paymentReference(),
                    "paid",
                    request.customerReference(),
                    request.amount(),
                    "EGP"
            );
        });

        PaymentResponse response = paymentService.createPayment(
                "aqua-seed-" + UUID.randomUUID(),
                new PaymentRequest(
                        serviceId,
                        new BigDecimal("100.00"),
                        null,
                        Map.of(billIdFieldId, "AQ-BILL-IT-1")
                ),
                customer.getEmail()
        );

        assertEquals("Completed", response.status());
        ArgumentCaptor<BillerAdapter.BillerPayRequest> dispatchedRequest =
                ArgumentCaptor.forClass(BillerAdapter.BillerPayRequest.class);
        verify(billerGateway).pay(dispatchedRequest.capture());
        assertEquals("AQUACO", dispatchedRequest.getValue().billerCode());
        assertEquals("AQ-BILL-IT-1", dispatchedRequest.getValue().customerReference());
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
                "SELECT s.service_id FROM biller_service s JOIN biller b "
                        + "ON b.biller_id = s.biller_id WHERE b.code = 'ELECTROCO' LIMIT 1",
                Integer.class
        );
        Integer meterFieldId = jdbcTemplate.queryForObject(
                "SELECT field_id FROM service_input_field WHERE service_id = ? "
                        + "AND field_key = 'meter_number' AND is_active = 1",
                Integer.class,
                serviceId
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
        jdbcTemplate.update(
                "INSERT INTO payment_input_value (payment_id, field_id, service_id, `value`) "
                        + "VALUES (?, ?, ?, ?)",
                paymentId,
                meterFieldId,
                serviceId,
                "MTR-IT"
        );
        Payment payment = paymentRepository.findById(paymentId).orElseThrow();
        payment.setNextActionAt(Instant.now().minusSeconds(60));
        paymentRepository.save(payment);

        return new CreatedPayment(paymentId, ref);
    }

    private record CreatedPayment(long paymentId, String paymentReference) {
    }
}