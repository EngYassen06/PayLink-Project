package com.paylink.paylink_backend.payment;

import com.paylink.paylink_backend.auth.AuthResponse;
import com.paylink.paylink_backend.auth.AuthService;
import com.paylink.paylink_backend.auth.RegisterRequest;
import com.paylink.paylink_backend.common.entity.Payment;
import com.paylink.paylink_backend.common.entity.TopUpMethod;
import com.paylink.paylink_backend.common.entity.User;
import com.paylink.paylink_backend.common.repository.UserRepository;
import com.paylink.paylink_backend.fraud.FraudService;
import com.paylink.paylink_backend.integration.BillerAdapter;
import com.paylink.paylink_backend.integration.BillerGateway;
import com.paylink.paylink_backend.payment.dtos.PaymentRequest;
import com.paylink.paylink_backend.payment.dtos.PaymentResponse;
import com.paylink.paylink_backend.payment.dtos.TopUpNetCallbackRequest;
import com.paylink.paylink_backend.payment.repository.PaymentRepository;
import com.paylink.paylink_backend.payment.service.PaymentService;
import com.paylink.paylink_backend.payment.service.TopUpNetCallbackService;
import com.paylink.paylink_backend.wallet.TopUpRequest;
import com.paylink.paylink_backend.wallet.WalletService;
import com.paylink.paylink_backend.wallet.WalletSummaryResponse;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

/**
 * The provider can settle a payment through its callback before the synchronous submit returns.
 * That ordering must not turn into an error for the caller after the money has moved.
 */
@SpringBootTest(properties = "payment.retry.poll-ms=3600000")
class FastCallbackOrderingIntegrationTest {

    @Autowired
    private AuthService authService;
    @Autowired
    private UserRepository userRepository;
    @Autowired
    private WalletService walletService;
    @Autowired
    private PaymentService paymentService;
    @Autowired
    private TopUpNetCallbackService topUpNetCallbackService;
    @Autowired
    private PaymentRepository paymentRepository;
    @Autowired
    private JdbcTemplate jdbcTemplate;

    @MockitoBean
    private BillerGateway billerGateway;
    @MockitoBean
    private FraudService fraudService;

    @Test
    void callbackSettlingDuringDispatchReturnsTheSettledPaymentInsteadOfFailingTheSubmit() {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        AuthResponse auth = authService.register(new RegisterRequest(
                "Fast Callback",
                "fast-callback-" + suffix + "@paylink.eg",
                "010" + suffix + "1234",
                "secret123"
        ));
        User customer = userRepository.findByEmail(auth.email()).orElseThrow();
        Integer userId = customer.getUserId();
        walletService.topUp(
                userId,
                new TopUpRequest(new BigDecimal("500.00"), TopUpMethod.SIMULATED_CARD, null)
        );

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

        when(billerGateway.pay(any())).thenAnswer(invocation -> {
            BillerAdapter.BillerPayRequest request = invocation.getArgument(0);
            // The provider's signed callback arrives while the submit is still in flight.
            topUpNetCallbackService.handleCallback(new TopUpNetCallbackRequest(
                    request.paymentReference(),
                    "01012345678",
                    "VODAFONE",
                    new BigDecimal("42.50"),
                    "EGP",
                    "success",
                    null,
                    Instant.now(),
                    null,
                    null
            ));
            return new BillerAdapter.BillerPayResponse(
                    "SUCCESS",
                    request.paymentReference(),
                    "provider accepted",
                    request.customerReference(),
                    request.amount(),
                    "EGP"
            );
        });

        PaymentResponse created = assertDoesNotThrow(() -> paymentService.createPayment(
                "fast-callback-" + UUID.randomUUID(),
                new PaymentRequest(
                        serviceId,
                        new BigDecimal("42.50"),
                        null,
                        Map.of(phoneFieldId, "01012345678")
                ),
                customer.getEmail()
        ));

        assertEquals("Completed", created.status());

        Payment settled = paymentRepository
                .findByPaymentReference(created.paymentReference())
                .orElseThrow();
        assertEquals("Completed", settled.getStatus());
        WalletSummaryResponse wallet = walletService.getWalletSummary(userId);
        assertEquals(0, wallet.heldBalance().compareTo(BigDecimal.ZERO));
        Integer completionEvents = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM outbox_event WHERE payment_id = ? "
                        + "AND event_type = 'PAYMENT_COMPLETED'",
                Integer.class,
                settled.getId()
        );
        assertEquals(1, completionEvents);
    }
}
