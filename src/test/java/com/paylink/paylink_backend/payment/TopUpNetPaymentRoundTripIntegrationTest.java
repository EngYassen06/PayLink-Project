package com.paylink.paylink_backend.payment;

import com.paylink.paylink_backend.auth.AuthResponse;
import com.paylink.paylink_backend.auth.AuthService;
import com.paylink.paylink_backend.auth.RegisterRequest;
import com.paylink.paylink_backend.common.entity.Payment;
import com.paylink.paylink_backend.common.entity.TopUpMethod;
import com.paylink.paylink_backend.common.entity.User;
import com.paylink.paylink_backend.common.repository.UserRepository;
import com.paylink.paylink_backend.fraud.service.FraudService;
import com.paylink.paylink_backend.payment.dtos.PaymentRequest;
import com.paylink.paylink_backend.payment.dtos.PaymentResponse;
import com.paylink.paylink_backend.payment.repository.PaymentInputValueRepository;
import com.paylink.paylink_backend.payment.repository.PaymentRepository;
import com.paylink.paylink_backend.payment.service.PaymentService;
import com.paylink.paylink_backend.wallet.TopUpRequest;
import com.paylink.paylink_backend.wallet.WalletService;
import com.paylink.paylink_backend.wallet.WalletSummaryResponse;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.http.MediaType;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = "payment.retry.poll-ms=3600000")
@AutoConfigureMockMvc
class TopUpNetPaymentRoundTripIntegrationTest {

    private static final String API_SECRET = "test-topup-api-secret";
    private static final String CALLBACK_SECRET = "test-topup-callback-secret";
    private static final AtomicReference<String> providerRequest = new AtomicReference<>();
    private static final AtomicReference<String> providerApiKey = new AtomicReference<>();
    private static final HttpServer provider = startProvider();

    @Autowired
    private AuthService authService;
    @Autowired
    private UserRepository userRepository;
    @Autowired
    private WalletService walletService;
    @Autowired
    private PaymentService paymentService;
    @Autowired
    private PaymentRepository paymentRepository;
    @Autowired
    private PaymentInputValueRepository paymentInputValueRepository;
    @Autowired
    private JdbcTemplate jdbcTemplate;
    @Autowired
    private MockMvc mockMvc;
    @MockitoBean
    private FraudService fraudService;

    @DynamicPropertySource
    static void providerProperties(DynamicPropertyRegistry registry) {
        registry.add("biller.topupnet.base-url",
                () -> "http://127.0.0.1:" + provider.getAddress().getPort());
        registry.add("biller.topupnet.api-secret", () -> API_SECRET);
        registry.add("biller.topupnet.callback-secret", () -> CALLBACK_SECRET);
    }

    @AfterAll
    static void stopProvider() {
        provider.stop(0);
    }

    @Test
    void canonicalPhoneAndAmountPersistEchoAndSettleThroughSignedCallback() throws Exception {
        Integer userId = registerCustomer();
        walletService.topUp(
                userId,
                new TopUpRequest(new BigDecimal("500.00"), TopUpMethod.SIMULATED_CARD, null)
        );
        User user = userRepository.findById(userId).orElseThrow();
        Integer serviceId = jdbcTemplate.queryForObject(
                "SELECT s.service_id FROM biller_service s JOIN biller b "
                        + "ON b.biller_id = s.biller_id WHERE b.code = 'TOPUPNET' "
                        + "AND s.code = 'MOBILE_TOPUP'",
                Integer.class
        );
        Integer phoneFieldId = jdbcTemplate.queryForObject(
                "SELECT field_id FROM service_input_field WHERE service_id = ? "
                        + "AND field_key = 'phone_number' AND is_active = 1",
                Integer.class,
                serviceId
        );

        PaymentResponse created = paymentService.createPayment(
                "topup-roundtrip-" + UUID.randomUUID(),
                new PaymentRequest(
                        serviceId,
                        new BigDecimal("42.50"),
                        null,
                        Map.of(phoneFieldId, " 01012345678 ")
                ),
                user.getEmail()
        );

        assertEquals("Unknown", created.status());
        assertEquals(API_SECRET, providerApiKey.get());
        assertEquals("01012345678",
                providerRequest.get().split("\"phoneNumber\":\"")[1].split("\"")[0]);
        assertTrue(providerRequest.get().contains("\"amount\":42.50"));

        Payment heldPayment = paymentRepository
                .findByPaymentReference(created.paymentReference())
                .orElseThrow();
        assertEquals(new BigDecimal("42.50"), heldPayment.getBillAmount());
        assertEquals("01012345678", paymentInputValueRepository
                .findByPayment_IdAndServiceInputField_FieldKey(heldPayment.getId(), "phone_number")
                .orElseThrow()
                .getValue());
        WalletSummaryResponse heldWallet = walletService.getWalletSummary(userId);
        assertTrue(heldWallet.heldBalance().compareTo(BigDecimal.ZERO) > 0);

        Instant completedAt = Instant.now().plusSeconds(1);
        byte[] callback = callbackBody(
                created.paymentReference(), "01012345678", "42.50", completedAt
        );
        mockMvc.perform(post("/api/callbacks/topupnet")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("X-Callback-Signature", sign(callback))
                        .content(callback))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/callbacks/topupnet")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("X-Callback-Signature", sign(callback))
                        .content(callback))
                .andExpect(status().isOk());

        Payment settled = paymentRepository
                .findByPaymentReference(created.paymentReference())
                .orElseThrow();
        assertEquals("Completed", settled.getStatus());
        assertEquals(new BigDecimal("42.50"), settled.getBillAmount());
        assertEquals(0, walletService.getWalletSummary(userId).heldBalance().compareTo(BigDecimal.ZERO));
        Integer completionEvents = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM outbox_event WHERE payment_id = ? "
                        + "AND event_type = 'PAYMENT_COMPLETED'",
                Integer.class,
                settled.getId()
        );
        assertEquals(1, completionEvents);
    }

    private Integer registerCustomer() {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        AuthResponse auth = authService.register(new RegisterRequest(
                "TopUp Round Trip",
                "topup-roundtrip-" + suffix + "@paylink.eg",
                "010" + suffix + "1234",
                "secret123"
        ));
        return userRepository.findByEmail(auth.email()).orElseThrow().getUserId();
    }

    private static HttpServer startProvider() {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext("/api/v1/topups", exchange -> {
                byte[] requestBytes = exchange.getRequestBody().readAllBytes();
                String body = new String(requestBytes, StandardCharsets.UTF_8);
                providerRequest.set(body);
                providerApiKey.set(exchange.getRequestHeaders().getFirst("X-API-Key"));
                String ref = body.split("\"paymentRef\":\"")[1].split("\"")[0];
                String phone = body.split("\"phoneNumber\":\"")[1].split("\"")[0];
                String amount = body.split("\"amount\":")[1].split("[,}]")[0];
                byte[] response = ("{\"paymentRef\":\"" + ref + "\",\"phoneNumber\":\""
                        + phone + "\",\"operator\":\"VODAFONE\",\"amount\":" + amount
                        + ",\"currency\":\"EGP\",\"status\":\"PENDING\","
                        + "\"callbackDelivered\":false,\"message\":\"accepted\"}")
                        .getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(202, response.length);
                exchange.getResponseBody().write(response);
                exchange.close();
            });
            server.start();
            return server;
        } catch (IOException ex) {
            throw new ExceptionInInitializerError(ex);
        }
    }

    private static byte[] callbackBody(
            String paymentReference,
            String phoneNumber,
            String amount,
            Instant completedAt
    ) {
        return ("{\"paymentRef\":\"" + paymentReference + "\",\"phoneNumber\":\""
                + phoneNumber + "\",\"operator\":\"VODAFONE\",\"amount\":" + amount
                + ",\"currency\":\"EGP\",\"status\":\"success\","
                + "\"failureReason\":null,\"completedAt\":\"" + completedAt + "\"}")
                .getBytes(StandardCharsets.UTF_8);
    }

    private static String sign(byte[] payload) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(CALLBACK_SECRET.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        return java.util.HexFormat.of().formatHex(mac.doFinal(payload));
    }
}
