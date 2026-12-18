package com.paylink.paylink_backend.payment;

import com.paylink.paylink_backend.auth.AuthResponse;
import com.paylink.paylink_backend.auth.AuthService;
import com.paylink.paylink_backend.auth.RegisterRequest;
import com.paylink.paylink_backend.common.entity.Payment;
import com.paylink.paylink_backend.common.entity.TopUpMethod;
import com.paylink.paylink_backend.common.entity.User;
import com.paylink.paylink_backend.common.repository.UserRepository;
import com.paylink.paylink_backend.integration.BillerAdapter;
import com.paylink.paylink_backend.integration.BillerGateway;
import com.paylink.paylink_backend.payment.repository.PaymentRepository;
import com.paylink.paylink_backend.payment.service.UnknownPaymentRetryService;
import com.paylink.paylink_backend.wallet.TopUpRequest;
import com.paylink.paylink_backend.wallet.WalletService;
import com.paylink.paylink_backend.wallet.WalletSummaryResponse;
import jakarta.servlet.Filter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.sql.PreparedStatement;
import java.sql.Statement;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "payment.retry.poll-ms=3600000",
        "biller.topupnet.callback-secret=test-callback-secret"
})
class TopUpNetCallbackIntegrationTest {

    private static final String CALLBACK_SECRET = "test-callback-secret";
    private static final String TEST_PHONE = "01012345678";

    @Autowired
    private WebApplicationContext webApplicationContext;

    @Autowired
    private Filter springSecurityFilterChain;

    @Autowired
    private AuthService authService;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private WalletService walletService;

    @Autowired
    private PaymentRepository paymentRepository;

    @Autowired
    private UnknownPaymentRetryService unknownPaymentRetryService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @MockitoBean
    private BillerGateway billerGateway;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .addFilters(springSecurityFilterChain)
                .build();
    }

    @Test
    void hardCase6_duplicateSuccessCallback_completesOnceAndIgnoresSecondWithZeroSideEffects() throws Exception {
        Integer userId = createTestCustomer();
        WalletSummaryResponse wallet = walletService.topUp(
                userId,
                new TopUpRequest(new BigDecimal("500.00"), TopUpMethod.SIMULATED_CARD, null)
        );

        BigDecimal amount = new BigDecimal("200.00");
        CreatedPayment created = createTopUpNetPayment(userId, wallet.walletId(), amount, "SentToBiller");
        walletService.holdFunds(userId.longValue(), amount, created.paymentReference());

        byte[] payload = buildCallbackPayload(
                created.paymentReference(), amount, "success", null, Instant.now().plusSeconds(1));
        String signature = sign(payload);

        // First callback (no JWT — verifies SecurityConfig permits /api/callbacks/**)
        mockMvc.perform(post("/api/callbacks/topupnet")
                        .header("X-Callback-Signature", signature)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paymentReference").value(created.paymentReference()))
                .andExpect(jsonPath("$.status").value("Completed"))
                .andExpect(jsonPath("$.duplicate").value(false));

        // Second identical callback (Hard Case 6)
        mockMvc.perform(post("/api/callbacks/topupnet")
                        .header("X-Callback-Signature", signature)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paymentReference").value(created.paymentReference()))
                .andExpect(jsonPath("$.status").value("Completed"))
                .andExpect(jsonPath("$.duplicate").value(true));

        Payment updated = paymentRepository.findById(created.paymentId()).orElseThrow();
        assertEquals("Completed", updated.getStatus());
        assertNull(updated.getNextActionAt());

        Integer callbackCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM callback_event WHERE event_key = ?",
                Integer.class,
                created.paymentReference() + ":SUCCESS"
        );
        assertEquals(1, callbackCount);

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
    }

    @Test
    void failedCallback_fromUnknown_refundsAndReleasesHold_andIgnoresDuplicate() throws Exception {
        Integer userId = createTestCustomer();
        WalletSummaryResponse wallet = walletService.topUp(
                userId,
                new TopUpRequest(new BigDecimal("500.00"), TopUpMethod.SIMULATED_CARD, null)
        );

        BigDecimal amount = new BigDecimal("200.00");
        CreatedPayment created = createTopUpNetPayment(userId, wallet.walletId(), amount, "Unknown");
        walletService.holdFunds(userId.longValue(), amount, created.paymentReference());

        byte[] payload = buildCallbackPayload(
                created.paymentReference(), amount, "failed",
                "Simulated carrier failure", Instant.now().plusSeconds(1));
        String signature = sign(payload);

        mockMvc.perform(post("/api/callbacks/topupnet")
                        .header("X-Callback-Signature", signature)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("Refunded"))
                .andExpect(jsonPath("$.duplicate").value(false));

        // Duplicate failed callback
        mockMvc.perform(post("/api/callbacks/topupnet")
                        .header("X-Callback-Signature", signature)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("Refunded"))
                .andExpect(jsonPath("$.duplicate").value(true));

        Payment updated = paymentRepository.findById(created.paymentId()).orElseThrow();
        assertEquals("Refunded", updated.getStatus());
        assertEquals("BILLER_REFUSED", updated.getFailureCode());
        assertEquals("Simulated carrier failure", updated.getFailureMessage());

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
    void callback_whenPaymentAlreadyCompleted_ignoresLateFailureCallback() throws Exception {
        Integer userId = createTestCustomer();
        WalletSummaryResponse wallet = walletService.topUp(
                userId,
                new TopUpRequest(new BigDecimal("500.00"), TopUpMethod.SIMULATED_CARD, null)
        );

        BigDecimal amount = new BigDecimal("100.00");
        CreatedPayment created = createTopUpNetPayment(
                userId, wallet.walletId(), amount, "Completed"
        );

        byte[] lateFailurePayload = buildCallbackPayload(
                created.paymentReference(), amount, "failed",
                "Late failure", Instant.now().plusSeconds(1));

        mockMvc.perform(post("/api/callbacks/topupnet")
                        .header("X-Callback-Signature", sign(lateFailurePayload))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(lateFailurePayload))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("Completed"))
                .andExpect(jsonPath("$.duplicate").value(true));

        Integer historyCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM payment_status_history WHERE payment_id = ?",
                Integer.class,
                created.paymentId()
        );
        assertEquals(0, historyCount);
    }

    @Test
    void concurrentCallbackAndRetryPoll_settlePaymentExactlyOnce() throws Exception {
        Integer userId = createTestCustomer();
        WalletSummaryResponse wallet = walletService.topUp(
                userId,
                new TopUpRequest(new BigDecimal("500.00"), TopUpMethod.SIMULATED_CARD, null)
        );

        BigDecimal amount = new BigDecimal("150.00");
        CreatedPayment created = createTopUpNetPayment(userId, wallet.walletId(), amount, "Unknown");
        walletService.holdFunds(userId.longValue(), amount, created.paymentReference());

        byte[] payload = buildCallbackPayload(
                created.paymentReference(), amount, "success", null, Instant.now().plusSeconds(1));
        String signature = sign(payload);
        BillerAdapter.BillerPayResponse verifiedSuccessResponse = new BillerAdapter.BillerPayResponse(
                "SUCCESS",
                created.paymentReference(),
                "verified success",
                TEST_PHONE,
                amount,
                "EGP"
        );

        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            Future<Integer> callbackFuture = executor.submit(() -> {
                ready.countDown();
                start.await(5, TimeUnit.SECONDS);
                return mockMvc.perform(post("/api/callbacks/topupnet")
                                .header("X-Callback-Signature", signature)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(payload))
                        .andReturn()
                        .getResponse()
                        .getStatus();
            });

            Future<Void> pollFuture = executor.submit(() -> {
                ready.countDown();
                start.await(5, TimeUnit.SECONDS);
                unknownPaymentRetryService.applyResult(created.paymentId(), verifiedSuccessResponse);
                return null;
            });

            ready.await(5, TimeUnit.SECONDS);
            start.countDown();

            assertEquals(200, callbackFuture.get(10, TimeUnit.SECONDS));
            pollFuture.get(10, TimeUnit.SECONDS);
        } finally {
            executor.shutdownNow();
        }

        Payment settled = paymentRepository.findById(created.paymentId()).orElseThrow();
        assertEquals("Completed", settled.getStatus());

        WalletSummaryResponse finalWallet = walletService.getWalletSummary(userId);
        assertEquals(0, BigDecimal.ZERO.compareTo(finalWallet.heldBalance()));
        assertEquals(0, new BigDecimal("350.00").compareTo(finalWallet.availableBalance()));

        Integer completedHistoryCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM payment_status_history WHERE payment_id = ? AND to_status = 'Completed'",
                Integer.class,
                created.paymentId()
        );
        assertEquals(1, completedHistoryCount);

        Integer completedOutboxCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM outbox_event WHERE payment_id = ? AND event_type = 'PAYMENT_COMPLETED'",
                Integer.class,
                created.paymentId()
        );
        assertEquals(1, completedOutboxCount);
    }

    @Test
    void callback_whenUnknownPaymentRef_returns404() throws Exception {
        byte[] payload = buildCallbackPayload(
                "PAY-DOES-NOT-EXIST", new BigDecimal("100.00"), "success",
                null, Instant.now().plusSeconds(1));

        mockMvc.perform(post("/api/callbacks/topupnet")
                        .header("X-Callback-Signature", sign(payload))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isNotFound());
    }

    @Test
    void callback_whenInvalidStatus_returns400() throws Exception {
        byte[] payload = buildCallbackPayload(
                "PAY-ANY", new BigDecimal("100.00"), "unknown_status",
                null, Instant.now().plusSeconds(1));

        mockMvc.perform(post("/api/callbacks/topupnet")
                        .header("X-Callback-Signature", sign(payload))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isBadRequest());
    }

    private Integer createTestCustomer() {
        String uniqueSuffix = UUID.randomUUID().toString().substring(0, 8);
        String email = "cb-it-" + uniqueSuffix + "@paylink.eg";
        String phone = String.format("010%08d", Math.abs(uniqueSuffix.hashCode() % 100000000));

        AuthResponse auth = authService.register(
                new RegisterRequest("Callback Test User", email, phone, "secret123")
        );
        User user = userRepository.findByEmail(auth.email()).orElseThrow();
        return user.getUserId();
    }

    private CreatedPayment createTopUpNetPayment(
            Integer userId,
            Integer walletId,
            BigDecimal amount,
            String status
    ) {
        Integer serviceId = jdbcTemplate.queryForObject(
                "SELECT service_id FROM biller_service WHERE code = 'MOBILE_TOPUP' LIMIT 1",
                Integer.class
        );
        Integer phoneFieldId = jdbcTemplate.queryForObject(
                "SELECT field_id FROM service_input_field WHERE service_id = ? "
                        + "AND field_key = 'phone_number' AND is_active = 1 LIMIT 1",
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
                            + "VALUES (?, ?, ?, ?, ?, ?, 0.0000, ?, 0)",
                    Statement.RETURN_GENERATED_KEYS
            );
            ps.setInt(1, userId);
            ps.setInt(2, walletId);
            ps.setInt(3, Objects.requireNonNull(serviceId));
            ps.setString(4, ref);
            ps.setString(5, idemKey);
            ps.setBigDecimal(6, amount);
            ps.setString(7, status);
            return ps;
        }, keyHolder);

        long paymentId = Objects.requireNonNull(keyHolder.getKey()).longValue();
        jdbcTemplate.update(
                "INSERT INTO payment_input_value (payment_id, field_id, service_id, value) "
                        + "VALUES (?, ?, ?, ?)",
                paymentId,
                Objects.requireNonNull(phoneFieldId),
                serviceId,
                TEST_PHONE
        );
        return new CreatedPayment(paymentId, ref);
    }

    private static byte[] buildCallbackPayload(
            String paymentReference,
            BigDecimal amount,
            String status,
            String failureReason,
            Instant completedAt
    ) {
        String reasonJson = failureReason == null ? "null" : "\"" + failureReason + "\"";
        String json = """
                {
                  "paymentRef": "%s",
                  "phoneNumber": "%s",
                  "operator": "VODAFONE",
                  "amount": %s,
                  "currency": "EGP",
                  "status": "%s",
                  "failureReason": %s,
                  "completedAt": "%s"
                }
                """.formatted(paymentReference, TEST_PHONE, amount.toPlainString(),
                status, reasonJson, completedAt.toString());
        return json.getBytes(StandardCharsets.UTF_8);
    }

    private static String sign(byte[] payload) throws Exception {
        Mac hmac = Mac.getInstance("HmacSHA256");
        hmac.init(new SecretKeySpec(
                CALLBACK_SECRET.getBytes(StandardCharsets.UTF_8),
                "HmacSHA256"
        ));
        return HexFormat.of().formatHex(hmac.doFinal(payload));
    }

    private record CreatedPayment(long paymentId, String paymentReference) {
    }
}
