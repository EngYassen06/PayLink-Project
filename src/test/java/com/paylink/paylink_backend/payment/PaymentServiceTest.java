package com.paylink.paylink_backend.payment;

import com.paylink.paylink_backend.common.entity.*;
import com.paylink.paylink_backend.common.exception.FraudCheckException;
import com.paylink.paylink_backend.common.exception.InsufficientFundsException;
import com.paylink.paylink_backend.common.repository.*;
import com.paylink.paylink_backend.fee.FeeBreakdown;
import com.paylink.paylink_backend.fee.FeeService;
import com.paylink.paylink_backend.fraud.service.FraudService;
import com.paylink.paylink_backend.integration.BillerGateway;
import com.paylink.paylink_backend.integration.BillerPayRequest;
import com.paylink.paylink_backend.integration.BillerPayResponse;
import com.paylink.paylink_backend.payment.dtos.PaymentRequest;
import com.paylink.paylink_backend.payment.dtos.PaymentResponse;
import com.paylink.paylink_backend.payment.repository.OutboxEventRepository;
import com.paylink.paylink_backend.payment.repository.PaymentInputValueRepository;
import com.paylink.paylink_backend.payment.repository.PaymentRepository;
import com.paylink.paylink_backend.payment.repository.PaymentStatusHistoryRepository;
import com.paylink.paylink_backend.payment.service.PaymentService;
import com.paylink.paylink_backend.wallet.WalletService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class PaymentServiceTest {

    @Mock private PaymentRepository paymentRepository;
    @Mock private PaymentInputValueRepository paymentInputValueRepository;
    @Mock private OutboxEventRepository outboxEventRepository;
    @Mock private PaymentStatusHistoryRepository paymentStatusHistoryRepository;
    @Mock private FraudService fraudService;
    @Mock private WalletService walletService;
    @Mock private UserRepository userRepository;
    @Mock private WalletRepository walletRepository;
    @Mock private BillerServiceRepository billerServiceRepository;
    @Mock private PromotionRepository promotionRepository;
    @Mock private BillerGateway billerGateway;
    @Mock private FeeService feeService;
    @Mock private ServiceInputFieldRepository serviceInputFieldRepository;

    @Spy
    private ObjectMapper objectMapper = new ObjectMapper();

    @InjectMocks
    private PaymentService paymentService;

    private User customer;
    private Wallet wallet;
    private BillerService billerService;
    private PaymentRequest request;

    private static final String EMAIL = "sara@paylink.com";
    private static final String IDEMPOTENCY_KEY = "idem-key-123";

    @BeforeEach
    void setUp() {
        customer = new User();
        customer.setUserId(1);
        customer.setEmail(EMAIL);

        wallet = new Wallet();

        Biller biller = new Biller();
        biller.setCode("ELECTRO");

        billerService = new BillerService();
        billerService.setBiller(biller);

        request = new PaymentRequest(
                10,
                new BigDecimal("350.00"),
                null,
                Map.of()
        );
    }

    private void stubCommonHappySetup() {
        when(paymentRepository.findByIdempotencyKeyAndCustomerEmail(IDEMPOTENCY_KEY, EMAIL))
                .thenReturn(Optional.empty());
        when(userRepository.findByEmail(EMAIL)).thenReturn(Optional.of(customer));
        when(walletRepository.findByUserId(1)).thenReturn(Optional.of(wallet));
        when(billerServiceRepository.findById(10)).thenReturn(Optional.of(billerService));
        when(feeService.calculateFee("ELECTRO", new BigDecimal("350.00")))
                .thenReturn(new FeeBreakdown(
                        new BigDecimal("350.00"),
                        new BigDecimal("2.50"),
                        new BigDecimal("352.50")
                ));
        when(paymentRepository.save(any(Payment.class))).thenAnswer(invocation -> {
            Payment p = invocation.getArgument(0);
            if (p.getId() == null) {
                p.setId(100L);
            }
            return p;
        });
    }

    @Test
    void createPayment_happyPath_completesAndCapturesHoldAndRecordsOutbox() {
        stubCommonHappySetup();

        BillerPayResponse billerResponse = mock(BillerPayResponse.class);
        when(billerResponse.status()).thenReturn("SUCCESS");
        when(billerResponse.billerReference()).thenReturn("BILLER-REF-999");
        when(billerGateway.pay(any(BillerPayRequest.class))).thenReturn(billerResponse);

        PaymentResponse result = paymentService.createPayment(IDEMPOTENCY_KEY, request, EMAIL);

        assertEquals("Completed", result.status());
        verify(walletService).holdFunds(eq(1L), eq(new BigDecimal("352.50")), anyString());
        verify(walletService).captureHold(anyString());
        verify(walletService, never()).releaseHold(anyString());

        ArgumentCaptor<OutboxEvent> outboxCaptor = ArgumentCaptor.forClass(OutboxEvent.class);
        verify(outboxEventRepository).save(outboxCaptor.capture());
        assertEquals("PAYMENT_COMPLETED", outboxCaptor.getValue().getEventType());
        assertTrue(outboxCaptor.getValue().getPayload().contains("BILLER-REF-999"));

        verify(paymentStatusHistoryRepository, times(4)).save(any(PaymentStatusHistory.class));
    }

    @Test
    void createPayment_billerFails_releasesHoldAndRecordsFailedOutbox() {
        stubCommonHappySetup();

        BillerPayResponse billerResponse = mock(BillerPayResponse.class);
        when(billerResponse.status()).thenReturn("FAILED");
        when(billerGateway.pay(any(BillerPayRequest.class))).thenReturn(billerResponse);

        PaymentResponse result = paymentService.createPayment(IDEMPOTENCY_KEY, request, EMAIL);

        assertEquals("Refunded", result.status());
        verify(walletService).holdFunds(eq(1L), eq(new BigDecimal("352.50")), anyString());
        verify(walletService).releaseHold(anyString());
        verify(walletService, never()).captureHold(anyString());

        ArgumentCaptor<OutboxEvent> outboxCaptor = ArgumentCaptor.forClass(OutboxEvent.class);
        verify(outboxEventRepository).save(outboxCaptor.capture());
        assertEquals("PAYMENT_FAILED", outboxCaptor.getValue().getEventType());
        assertTrue(outboxCaptor.getValue().getPayload().contains("BILLER_REFUSED"));

        verify(paymentStatusHistoryRepository, times(5)).save(any(PaymentStatusHistory.class));
    }

    @Test
    void createPayment_billerTimeout_setsUnknownAndNextActionAtAndKeepsHold() {
        stubCommonHappySetup();

        when(billerGateway.pay(any(BillerPayRequest.class)))
                .thenThrow(new RuntimeException("Read timed out"));

        PaymentResponse result = paymentService.createPayment(IDEMPOTENCY_KEY, request, EMAIL);

        assertEquals("Unknown", result.status());
        verify(walletService).holdFunds(eq(1L), eq(new BigDecimal("352.50")), anyString());
        verify(walletService, never()).captureHold(anyString());
        verify(walletService, never()).releaseHold(anyString());
        verify(outboxEventRepository, never()).save(any(OutboxEvent.class));

        ArgumentCaptor<Payment> paymentCaptor = ArgumentCaptor.forClass(Payment.class);
        verify(paymentRepository, atLeastOnce()).save(paymentCaptor.capture());
        Payment lastSaved = paymentCaptor.getValue();
        assertEquals("Unknown", lastSaved.getStatus());
        assertNotNull(lastSaved.getNextActionAt());
        assertTrue(lastSaved.getNextActionAt().isAfter(Instant.now().minusSeconds(5)));
    }

    @Test
    void createPayment_duplicateIdempotencyKey_returnsExistingWithoutRecharging() {
        Payment existing = new Payment();
        existing.setId(55L);
        existing.setPaymentReference("PAY-EXISTING");
        existing.setIdempotencyKey(IDEMPOTENCY_KEY);
        existing.setStatus("Completed");
        existing.setBillAmount(new BigDecimal("350.00"));
        existing.setFeeAmount(new BigDecimal("2.50"));
        existing.setCustomer(customer);
        existing.setService(billerService);

        when(paymentRepository.findByIdempotencyKeyAndCustomerEmail(IDEMPOTENCY_KEY, EMAIL))
                .thenReturn(Optional.of(existing));

        PaymentResponse result = paymentService.createPayment(IDEMPOTENCY_KEY, request, EMAIL);

        assertEquals("PAY-EXISTING", result.paymentReference());
        assertEquals("Completed", result.status());
        verifyNoInteractions(fraudService, walletService, billerGateway, feeService);
        verify(paymentRepository, never()).save(any());
    }

    @Test
    void createPayment_fraudCheckFails_rejectsPaymentAndRecordsOutbox() {
        stubCommonHappySetup();
        doThrow(new FraudCheckException("DAILY_LIMIT_EXCEEDED", "Daily limit exceeded"))
                .when(fraudService).validatePayment(1, new BigDecimal("350.00"));

        assertThrows(FraudCheckException.class,
                () -> paymentService.createPayment(IDEMPOTENCY_KEY, request, EMAIL));

        verify(walletService, never()).holdFunds(anyLong(), any(), anyString());
        verify(billerGateway, never()).pay(any());

        ArgumentCaptor<OutboxEvent> outboxCaptor = ArgumentCaptor.forClass(OutboxEvent.class);
        verify(outboxEventRepository).save(outboxCaptor.capture());
        assertEquals("PAYMENT_FAILED", outboxCaptor.getValue().getEventType());
        assertTrue(outboxCaptor.getValue().getPayload().contains("Daily limit exceeded"));
    }

    @Test
    void createPayment_insufficientFunds_rejectsPaymentAndRecordsOutbox() {
        stubCommonHappySetup();
        doThrow(new InsufficientFundsException("Insufficient balance"))
                .when(walletService).holdFunds(eq(1L), eq(new BigDecimal("352.50")), anyString());

        assertThrows(InsufficientFundsException.class,
                () -> paymentService.createPayment(IDEMPOTENCY_KEY, request, EMAIL));

        verify(billerGateway, never()).pay(any());

        ArgumentCaptor<OutboxEvent> outboxCaptor = ArgumentCaptor.forClass(OutboxEvent.class);
        verify(outboxEventRepository).save(outboxCaptor.capture());
        assertEquals("PAYMENT_FAILED", outboxCaptor.getValue().getEventType());
        assertTrue(outboxCaptor.getValue().getPayload().contains("Insufficient balance"));
    }
}