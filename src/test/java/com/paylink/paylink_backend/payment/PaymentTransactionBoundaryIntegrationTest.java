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
import com.paylink.paylink_backend.payment.service.UnknownPaymentRetryService;
import com.paylink.paylink_backend.wallet.TopUpRequest;
import com.paylink.paylink_backend.wallet.WalletService;
import com.paylink.paylink_backend.wallet.WalletSummaryResponse;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.reset;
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
    private UnknownPaymentRetryService unknownPaymentRetryService;
    @Autowired
    private JdbcTemplate jdbcTemplate;

    @MockitoBean
    private BillerGateway billerGateway;
    @MockitoBean
    private OutboxEventRepository outboxEventRepository;
    @MockitoBean
    private FraudService fraudService;

    @Test
    void postProviderOutboxFailureLeavesThePaymentDueForRecoveryInsteadOfStrandingIt() {
        Fixture fixture = newCustomerWithElectricityService();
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
        assertThrows(
                IllegalStateException.class,
                () -> paymentService.createPayment(
                        idempotencyKey,
                        new PaymentRequest(
                                fixture.serviceId(),
                                new BigDecimal("100.00"),
                                null,
                                Map.of(fixture.meterFieldId(), " MTR-BOUNDARY ")
                        ),
                        fixture.email()
                )
        );

        Payment persisted = paymentRepository
                .findByIdempotencyKeyAndCustomerEmail(idempotencyKey, fixture.email())
                .orElseThrow();
        assertEquals("SentToBiller", persisted.getStatus());
        assertTrue(persisted.getPaymentReference().startsWith("PAY-"));
        assertNotNull(
                persisted.getNextActionAt(),
                "a dispatch that never finalised must carry a due recovery time"
        );
        assertEquals("MTR-BOUNDARY", jdbcTemplate.queryForObject(
                "SELECT `value` FROM payment_input_value WHERE payment_id = ? AND field_id = ?",
                String.class,
                persisted.getId(),
                fixture.meterFieldId()
        ));
        WalletSummaryResponse wallet = walletService.getWalletSummary(fixture.userId());
        assertTrue(wallet.heldBalance().compareTo(BigDecimal.ZERO) > 0);

        assertTrue(
                paymentRepository.findByStatusInAndNextActionAtLessThanEqual(
                                List.of("Unknown", "SentToBiller"),
                                Instant.now().plusSeconds(120)
                        ).stream()
                        .anyMatch(payment -> payment.getId().equals(persisted.getId())),
                "the retry worker must select the stranded payment once it is due"
        );
    }

    @Test
    void reconciliationSettlesAPaymentWhoseDispatchNeverFinalised() {
        Fixture fixture = newCustomerWithElectricityService();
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

        String idempotencyKey = "boundary-recovery-" + UUID.randomUUID();
        assertThrows(
                IllegalStateException.class,
                () -> paymentService.createPayment(
                        idempotencyKey,
                        new PaymentRequest(
                                fixture.serviceId(),
                                new BigDecimal("100.00"),
                                null,
                                Map.of(fixture.meterFieldId(), " MTR-RECOVERY ")
                        ),
                        fixture.email()
                )
        );

        Payment stranded = paymentRepository
                .findByIdempotencyKeyAndCustomerEmail(idempotencyKey, fixture.email())
                .orElseThrow();
        assertEquals("SentToBiller", stranded.getStatus());
        assertTrue(walletService.getWalletSummary(fixture.userId())
                .heldBalance().compareTo(BigDecimal.ZERO) > 0);

        reset(outboxEventRepository);
        when(billerGateway.queryStatus(eq("ELECTROCO"), anyString()))
                .thenReturn(new BillerAdapter.BillerPayResponse(
                        "SUCCESS",
                        stranded.getPaymentReference(),
                        "provider confirms the payment",
                        "MTR-RECOVERY",
                        new BigDecimal("100.00"),
                        "EGP"
                ));

        BillerAdapter.BillerPayResponse recovery =
                unknownPaymentRetryService.queryBiller(stranded.getId());
        assertNotNull(recovery, "the recovery query must reach the provider for a due SentToBiller payment");
        unknownPaymentRetryService.applyResult(stranded.getId(), recovery);

        Payment settled = paymentRepository.findById(stranded.getId()).orElseThrow();
        assertEquals("Completed", settled.getStatus());
        assertEquals(0, walletService.getWalletSummary(fixture.userId())
                .heldBalance().compareTo(BigDecimal.ZERO));
    }

    private Fixture newCustomerWithElectricityService() {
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
        return new Fixture(auth.email(), userId, serviceId, meterFieldId);
    }

    private record Fixture(String email, Integer userId, Integer serviceId, Integer meterFieldId) {
    }
}
