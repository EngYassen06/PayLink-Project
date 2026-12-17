package com.paylink.paylink_backend.payment;

import com.paylink.paylink_backend.auth.AuthResponse;
import com.paylink.paylink_backend.auth.AuthService;
import com.paylink.paylink_backend.auth.RegisterRequest;
import com.paylink.paylink_backend.common.entity.Payment;
import com.paylink.paylink_backend.common.entity.TopUpMethod;
import com.paylink.paylink_backend.common.entity.User;
import com.paylink.paylink_backend.common.repository.UserRepository;
import com.paylink.paylink_backend.integration.BillerGateway;
import com.paylink.paylink_backend.payment.repository.PaymentRepository;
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

import java.math.BigDecimal;
import java.sql.PreparedStatement;
import java.sql.Statement;
import java.util.Objects;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = "payment.retry.poll-ms=3600000")
class TopUpNetCallbackIntegrationTest {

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

        String payload = """
                {
                  "paymentRef": "%s",
                  "phoneNumber": "01012345678",
                  "operator": "VODAFONE",
                  "amount": 200.00,
                  "currency": "EGP",
                  "status": "success",
                  "failureReason": null,
                  "completedAt": "2026-12-18T00:00:00Z"
                }
                """.formatted(created.paymentReference());

        // First callback (no JWT — verifies SecurityConfig permits /api/callbacks/**)
        mockMvc.perform(post("/api/callbacks/topupnet")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paymentReference").value(created.paymentReference()))
                .andExpect(jsonPath("$.status").value("Completed"))
                .andExpect(jsonPath("$.duplicate").value(false));

        // Second identical callback (Hard Case 6)
        mockMvc.perform(post("/api/callbacks/topupnet")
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

        String payload = """
                {
                  "paymentRef": "%s",
                  "phoneNumber": "01012345678",
                  "operator": "VODAFONE",
                  "amount": 200.00,
                  "currency": "EGP",
                  "status": "failed",
                  "failureReason": "Simulated carrier failure",
                  "completedAt": "2026-12-18T00:00:00Z"
                }
                """.formatted(created.paymentReference());

        mockMvc.perform(post("/api/callbacks/topupnet")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("Refunded"))
                .andExpect(jsonPath("$.duplicate").value(false));

        // Duplicate failed callback
        mockMvc.perform(post("/api/callbacks/topupnet")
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

        CreatedPayment created = createTopUpNetPayment(
                userId, wallet.walletId(), new BigDecimal("100.00"), "Completed"
        );

        String lateFailurePayload = """
                {
                  "paymentRef": "%s",
                  "status": "failed",
                  "failureReason": "Late failure"
                }
                """.formatted(created.paymentReference());

        mockMvc.perform(post("/api/callbacks/topupnet")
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
    void callback_whenUnknownPaymentRef_returns404() throws Exception {
        String payload = """
                {
                  "paymentRef": "PAY-DOES-NOT-EXIST",
                  "status": "success"
                }
                """;

        mockMvc.perform(post("/api/callbacks/topupnet")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isNotFound());
    }

    @Test
    void callback_whenInvalidStatus_returns400() throws Exception {
        String payload = """
                {
                  "paymentRef": "PAY-ANY",
                  "status": "unknown_status"
                }
                """;

        mockMvc.perform(post("/api/callbacks/topupnet")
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
        return new CreatedPayment(paymentId, ref);
    }

    private record CreatedPayment(long paymentId, String paymentReference) {
    }
}