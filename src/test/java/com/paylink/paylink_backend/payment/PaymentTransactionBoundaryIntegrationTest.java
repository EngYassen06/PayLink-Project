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
import com.paylink.paylink_backend.payment.repository.OutboxEventRepository;
import com.paylink.paylink_backend.payment.repository.PaymentRepository;
import com.paylink.paylink_backend.payment.service.PaymentService;
import com.paylink.paylink_backend.wallet.TopUpRequest;
import com.paylink.paylink_backend.wallet.WalletService;
import com.paylink.paylink_backend.wallet.WalletSummaryResponse;
import java.math.BigDecimal;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.when;

@SpringBootTest(properties = "payment.retry.poll-ms=3600000")
class PaymentTransactionBoundaryIntegrationTest {

    @Autowired
    private AuthService authService;
    @Autowired
    private UserRepository userRepository;
    @Autowired
    private WalletService walletService;
    @Autowired
    private PaymentRepository paymentRepository;
    @Autowired
    private PaymentService paymentService;
    @Autowired
    private JdbcTemplate jdbcTemplate;

    @MockitoBean
    private BillerGateway billerGateway;
    @MockitoBean
    private OutboxEventRepository outboxEventRepository;
    @MockitoBean
    private FraudService fraudService;

    @Test
    void postProviderOutboxFailureRollsBackFinalisationButPreservesCommittedHoldAndReference() {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        AuthResponse auth = authService.register(new RegisterRequest(
                "Transaction Boundary",
                "transaction-boundary-" + suffix + "@paylink.eg",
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
                        + "ON b.biller_id = s.biller_id WHERE b.code = 'ELECTROCO' "
                        + "AND s.code = 'ELECTRICITY_BILL'",
                Integer.class
        );
        Integer meterFieldId = jdbcTemplate.queryForObject(
                "SELECT field_id FROM service_input_field WHERE service_id = ? "
                        + "AND field_key = 'meter_number' AND is_active = 1",
                Integer.class,
                serviceId
        );
        when(billerGateway.pay(any())).thenAnswer(invocation -> {
            BillerAdapter.BillerPayRequest request = invocation.getArgument(0);
            return new BillerAdapter.BillerPayResponse(
                    "SUCCESS",
                    request.paymentReference(),
                    "provider accepted",
                    request.customerReference(),
                    request.amount(),
                    "EGP"
            );
        });
        doThrow(new IllegalStateException("simulated outbox failure"))
                .when(outboxEventRepository).save(any());

        String idempotencyKey = "boundary-" + UUID.randomUUID();
        org.junit.jupiter.api.Assertions.assertThrows(
                IllegalStateException.class,
                () -> paymentService.createPayment(
                        idempotencyKey,
                        new PaymentRequest(
                                serviceId,
                                new BigDecimal("100.00"),
                                null,
                                Map.of(meterFieldId, " MTR-BOUNDARY ")
                        ),
                        customer.getEmail()
                )
        );

        Payment persisted = paymentRepository
                .findByIdempotencyKeyAndCustomerEmail(idempotencyKey, customer.getEmail())
                .orElseThrow();
        assertEquals("SentToBiller", persisted.getStatus());
        assertTrue(persisted.getPaymentReference().startsWith("PAY-"));
        assertEquals("MTR-BOUNDARY", jdbcTemplate.queryForObject(
                "SELECT `value` FROM payment_input_value WHERE payment_id = ? AND field_id = ?",
                String.class,
                persisted.getId(),
                meterFieldId
        ));
        WalletSummaryResponse wallet = walletService.getWalletSummary(userId);
        assertTrue(wallet.heldBalance().compareTo(BigDecimal.ZERO) > 0);
    }
}
