package com.paylink.paylink_backend.payment;

import com.paylink.paylink_backend.common.entity.*;
import com.paylink.paylink_backend.common.exception.FraudCheckException;
import com.paylink.paylink_backend.common.exception.InsufficientFundsException;
import com.paylink.paylink_backend.common.exception.ResourceNotFoundException;
import com.paylink.paylink_backend.common.repository.*;
import com.paylink.paylink_backend.fee.FeeBreakdown;
import com.paylink.paylink_backend.fee.FeeService;
import com.paylink.paylink_backend.fraud.FraudService;
import com.paylink.paylink_backend.integration.AquaCoAdapter;
import com.paylink.paylink_backend.integration.BillerAdapterFactory;
import com.paylink.paylink_backend.integration.BillerGateway;
import com.paylink.paylink_backend.integration.BillerGatewayImpl;
import com.paylink.paylink_backend.integration.ElectroCoAdapter;
import com.paylink.paylink_backend.integration.TopUpNetAdapter;
import com.paylink.paylink_backend.integration.BillerAdapter.BillerPayRequest;
import com.paylink.paylink_backend.integration.BillerAdapter.BillerPayResponse;
import com.paylink.paylink_backend.payment.dtos.PaymentCreationResult;
import com.paylink.paylink_backend.payment.dtos.PaymentLookupResponse;
import com.paylink.paylink_backend.payment.dtos.PaymentRequest;
import com.paylink.paylink_backend.payment.dtos.PaymentResponse;
import com.paylink.paylink_backend.payment.dtos.TopUpNetCallbackRequest;
import com.paylink.paylink_backend.payment.repository.OutboxEventRepository;
import com.paylink.paylink_backend.payment.repository.PaymentInputValueRepository;
import com.paylink.paylink_backend.payment.repository.PaymentRepository;
import com.paylink.paylink_backend.payment.repository.PaymentStatusHistoryRepository;
import com.paylink.paylink_backend.payment.service.AgentCommissionCalculator;
import com.paylink.paylink_backend.payment.service.PaymentService;
import com.paylink.paylink_backend.wallet.WalletService;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.ObjectMapper;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith({MockitoExtension.class, OutputCaptureExtension.class})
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

    @Spy
    private AgentCommissionCalculator agentCommissionCalculator =
            new AgentCommissionCalculator(org.mockito.Mockito.mock(
                    com.paylink.paylink_backend.common.repository.SystemConfigRepository.class));

    @InjectMocks
    private PaymentService paymentService;

    private User customer;
    private Wallet wallet;
    private BillerService billerService;
    private PaymentRequest request;
    private final Map<String, String> savedInputValues = new HashMap<>();
    private final Map<String, Payment> savedPayments = new HashMap<>();

    private static final String EMAIL = "sara@paylink.com";
    private static final String IDEMPOTENCY_KEY = "idem-key-123";

    @BeforeEach
    void setUp() {
        customer = new User();
        customer.setUserId(1);
        customer.setEmail(EMAIL);

        wallet = new Wallet();

        Biller biller = new Biller();
        biller.setId(5);
        biller.setCode("ELECTROCO");
        biller.setIsActive(true);

        billerService = new BillerService();
        billerService.setBiller(biller);
        billerService.setIsActive(true);

        FeeRule feeRule = new FeeRule();
        billerService.setFeeRule(feeRule);

        ServiceInputField field = new ServiceInputField();
        field.setId(100);
        field.setService(billerService);
        field.setFieldKey("meter_number");
        field.setLabel("Meter number");
        field.setIsRequired(true);
        field.setIsActive(true);
        billerService.setInputFields(List.of(field));
        lenient().when(serviceInputFieldRepository.findById(100)).thenReturn(Optional.of(field));

        request = new PaymentRequest(
                10,
                new BigDecimal("350.00"),
                null,
                Map.of(100, "MTR-1001")
        );
    }

    private void stubCommonSetup() {
        lenient().when(paymentRepository.findByIdempotencyKeyAndCustomerEmail(IDEMPOTENCY_KEY, EMAIL))
                .thenReturn(Optional.empty());
        when(userRepository.findByEmail(EMAIL)).thenReturn(Optional.of(customer));
        lenient().when(walletRepository.findByUserId(1)).thenReturn(Optional.of(wallet));
        lenient().when(billerServiceRepository.findById(10)).thenReturn(Optional.of(billerService));
    }

    private void stubCommonHappySetup() {
        stubCommonSetup();

        lenient().when(paymentInputValueRepository.save(any(PaymentInputValue.class)))
                .thenAnswer(invocation -> {
                    PaymentInputValue value = invocation.getArgument(0);
                    savedInputValues.put(
                            value.getServiceInputField().getFieldKey(), value.getValue());
                    return value;
                });
        lenient().when(paymentInputValueRepository
                .findByPayment_IdAndServiceInputField_FieldKey(anyLong(), anyString()))
                .thenAnswer(invocation -> {
                    String value = savedInputValues.get(invocation.getArgument(1));
                    if (value == null) {
                        return Optional.empty();
                    }
                    PaymentInputValue inputValue = new PaymentInputValue();
                    inputValue.setValue(value);
                    return Optional.of(inputValue);
                });

        when(feeService.calculateFee(any(FeeRule.class), eq(new BigDecimal("350.00"))))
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
            savedPayments.put(p.getPaymentReference(), p);
            return p;
        });
        lenient().when(paymentRepository.findByPaymentReferenceForUpdate(anyString()))
                .thenAnswer(invocation -> Optional.ofNullable(
                        savedPayments.get(invocation.getArgument(0))));
    }

    @Test
    void createPayment_happyPath_completesAndCapturesHoldAndRecordsOutbox() {
        stubCommonHappySetup();

        when(billerGateway.pay(any(BillerPayRequest.class))).thenAnswer(invocation ->
                verifiedResponse(invocation.getArgument(0), "SUCCESS"));

        PaymentResponse result = paymentService.createPayment(IDEMPOTENCY_KEY, request, EMAIL);

        assertEquals("Completed", result.status());
        verify(walletService).holdFunds(eq(1L), eq(new BigDecimal("352.50")), anyString());
        verify(walletService).captureHold(anyString());
        verify(walletService, never()).releaseHold(anyString());

        ArgumentCaptor<OutboxEvent> outboxCaptor = ArgumentCaptor.forClass(OutboxEvent.class);
        verify(outboxEventRepository).save(outboxCaptor.capture());
        assertEquals("PAYMENT_COMPLETED", outboxCaptor.getValue().getEventType());
        assertTrue(outboxCaptor.getValue().getPayload().contains("\"billerReference\":\"PAY-"));

        verify(paymentStatusHistoryRepository, times(4)).save(any(PaymentStatusHistory.class));

        verify(walletService, never()).creditCommission(
                anyLong(),
                any(BigDecimal.class),
                anyString()
        );
    }

    @Test
    void createPayment_billerFails_releasesHoldAndRecordsFailedOutbox() {
        stubCommonHappySetup();

        when(billerGateway.pay(any(BillerPayRequest.class))).thenAnswer(invocation ->
                verifiedResponse(invocation.getArgument(0), "FAILED"));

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

        verify(walletService, never()).creditCommission(
                anyLong(),
                any(BigDecimal.class),
                anyString()
        );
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
    void createPayment_missingRequiredBillerInputIsRejectedBeforeHoldingFunds() {
        stubCommonSetup();
        PaymentRequest missingInput = new PaymentRequest(
                10,
                new BigDecimal("350.00"),
                null,
                Map.of()
        );

        assertThrows(IllegalArgumentException.class,
                () -> paymentService.createPayment(IDEMPOTENCY_KEY, missingInput, EMAIL));

        verify(walletService, never()).holdFunds(anyLong(), any(), anyString());
        verify(billerGateway, never()).pay(any());
    }

    @Test
    void createPayment_rejectsExcessAmountScaleBeforePersistenceOrHold() {
        PaymentRequest invalidAmount = new PaymentRequest(
                10,
                new BigDecimal("350.001"),
                null,
                Map.of(100, "MTR-1001")
        );

        assertThrows(IllegalArgumentException.class,
                () -> paymentService.createPayment(IDEMPOTENCY_KEY, invalidAmount, EMAIL));

        verifyNoInteractions(paymentRepository, walletService, billerGateway);
    }

    @Test
    void createPayment_mismatchedTerminalProviderDataStaysUnknownAndKeepsHold() {
        stubCommonHappySetup();
        when(billerGateway.pay(any(BillerPayRequest.class))).thenAnswer(invocation -> {
            BillerPayRequest payRequest = invocation.getArgument(0);
            return new BillerPayResponse(
                    "SUCCESS",
                    payRequest.paymentReference(),
                    "paid",
                    payRequest.customerReference(),
                    new BigDecimal("351.00"),
                    payRequest.currency()
            );
        });

        PaymentResponse result = paymentService.createPayment(IDEMPOTENCY_KEY, request, EMAIL);

        assertEquals("Unknown", result.status());
        verify(walletService).holdFunds(eq(1L), eq(new BigDecimal("352.50")), anyString());
        verify(walletService, never()).captureHold(anyString());
        verify(walletService, never()).releaseHold(anyString());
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

    @Test
    void createPayment_successWithAgent_resolvesAgentAndRecordsCommissionInOutbox() {
        stubCommonHappySetup();

        User agent = new User();
        agent.setUserId(2);
        agent.setRole(Role.AGENT);
        when(userRepository.findById(2)).thenReturn(Optional.of(agent));

        PaymentRequest agentRequest = new PaymentRequest(
                10,
                new BigDecimal("350.00"),
                null,
                Map.of(100, "MTR-1001"),
                2
        );

        when(billerGateway.pay(any(BillerPayRequest.class))).thenAnswer(invocation ->
                verifiedResponse(invocation.getArgument(0), "SUCCESS"));

        PaymentResponse result = paymentService.createPayment(
                IDEMPOTENCY_KEY,
                agentRequest,
                EMAIL
        );

        assertEquals("Completed", result.status());

        verify(paymentRepository, atLeastOnce()).save(argThat(payment ->
                payment.getAgent() != null
                        && payment.getAgent().getUserId().equals(2)
                        && payment.getCommissionRate() != null
                        && payment.getCommissionRate().compareTo(new BigDecimal("0.40")) == 0
                        && payment.getCommissionAmount() != null
                        && payment.getCommissionAmount().compareTo(new BigDecimal("1.0000")) == 0
        ));

        ArgumentCaptor<OutboxEvent> captor = ArgumentCaptor.forClass(OutboxEvent.class);
        verify(outboxEventRepository).save(captor.capture());

        OutboxEvent savedEvent = captor.getValue();
        assertEquals("PAYMENT_COMPLETED", savedEvent.getEventType());
        assertTrue(savedEvent.getPayload().contains("\"agentId\":2"));
        assertTrue(savedEvent.getPayload().contains("\"commissionAmount\":1.0000"));

        verify(walletService, never()).creditCommission(
                anyLong(), any(BigDecimal.class), anyString()
        );
    }

    @Test
    void createPayment_unknownAgentId_throwsResourceNotFound() {
        stubCommonSetup();
        when(userRepository.findById(999)).thenReturn(Optional.empty());

        PaymentRequest invalidAgentRequest = new PaymentRequest(
                10,
                new BigDecimal("350.00"),
                null,
                Map.of(100, "MTR-1001"),
                999
        );

        assertThrows(
                ResourceNotFoundException.class,
                () -> paymentService.createPayment(IDEMPOTENCY_KEY, invalidAgentRequest, EMAIL)
        );

        verify(walletService, never()).holdFunds(anyLong(), any(), anyString());
        verify(billerGateway, never()).pay(any());
    }

    @Test
    void getPaymentWithHistory_returnsPaymentAndHistory() {
        Payment payment = createLookupPayment(200L, "PAY-200");

        User employee = new User();
        employee.setFullName("Support Employee");

        PaymentStatusHistory history = createLookupHistory(
                "Initiated",
                "Completed",
                "BILLER_CONFIRMED",
                employee
        );

        when(paymentRepository.findByPaymentReference("PAY-200"))
                .thenReturn(Optional.of(payment));

        when(paymentStatusHistoryRepository.findByPaymentIdOrderByChangedAt(200L))
                .thenReturn(List.of(history));

        PaymentLookupResponse result =
                paymentService.getPaymentWithHistory("PAY-200");

        assertNotNull(result);

        assertEquals("PAY-200", result.payment().paymentReference());
        assertEquals("Completed", result.payment().status());
        assertEquals(new BigDecimal("50.00"), result.payment().amount());
        assertEquals(new BigDecimal("2.50"), result.payment().fee());
        assertEquals(new BigDecimal("52.50"), result.payment().totalAmount());

        assertEquals(1, result.statusHistory().size());

        assertEquals("Initiated", result.statusHistory().get(0).fromStatus());
        assertEquals("Completed", result.statusHistory().get(0).toStatus());
        assertEquals("BILLER_CONFIRMED", result.statusHistory().get(0).trigger());
        assertEquals("Support Employee", result.statusHistory().get(0).changedBy());

        verify(paymentRepository).findByPaymentReference("PAY-200");
        verify(paymentStatusHistoryRepository)
                .findByPaymentIdOrderByChangedAt(200L);
    }

    @Test
    void getPaymentWithHistory_paymentNotFound_throws404() {
        when(paymentRepository.findByPaymentReference("INVALID"))
                .thenReturn(Optional.empty());

        assertThrows(
                ResourceNotFoundException.class,
                () -> paymentService.getPaymentWithHistory("INVALID")
        );

        verify(paymentStatusHistoryRepository, never())
                .findByPaymentIdOrderByChangedAt(anyLong());
    }

    @Test
    void getPaymentWithHistory_noHistory_returnsEmptyList() {
        Payment payment = createLookupPayment(201L, "PAY-201");

        when(paymentRepository.findByPaymentReference("PAY-201"))
                .thenReturn(Optional.of(payment));

        when(paymentStatusHistoryRepository.findByPaymentIdOrderByChangedAt(201L))
                .thenReturn(List.of());

        PaymentLookupResponse result =
                paymentService.getPaymentWithHistory("PAY-201");

        assertNotNull(result);
        assertTrue(result.statusHistory().isEmpty());
    }

    @Test
    void getPaymentWithHistory_automaticTransition_returnsNullChangedBy() {
        Payment payment = createLookupPayment(202L, "PAY-202");

        PaymentStatusHistory history = createLookupHistory(
                "Initiated",
                "FundsHeld",
                "FUNDS_HELD_SUCCESS",
                null
        );

        when(paymentRepository.findByPaymentReference("PAY-202"))
                .thenReturn(Optional.of(payment));

        when(paymentStatusHistoryRepository.findByPaymentIdOrderByChangedAt(202L))
                .thenReturn(List.of(history));

        PaymentLookupResponse result =
                paymentService.getPaymentWithHistory("PAY-202");

        assertNull(result.statusHistory().get(0).changedBy());
    }

    @Test
    void createPayment_nonAgentUserId_throwsException() {
        stubCommonSetup();

        User nonAgent = new User();
        nonAgent.setUserId(3);
        nonAgent.setRole(Role.CUSTOMER);
        when(userRepository.findById(3)).thenReturn(Optional.of(nonAgent));

        PaymentRequest invalidRoleRequest = new PaymentRequest(
                10,
                new BigDecimal("350.00"),
                null,
                Map.of(100, "MTR-1001"),
                3
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> paymentService.createPayment(IDEMPOTENCY_KEY, invalidRoleRequest, EMAIL)
        );

        verify(walletService, never()).holdFunds(anyLong(), any(), anyString());
        verify(billerGateway, never()).pay(any());
    }

    @Test
    void getPaymentWithHistory_usesCorrectPaymentId() {
        Payment payment = createLookupPayment(203L, "PAY-203");

        when(paymentRepository.findByPaymentReference("PAY-203"))
                .thenReturn(Optional.of(payment));

        when(paymentStatusHistoryRepository.findByPaymentIdOrderByChangedAt(203L))
                .thenReturn(List.of());

        paymentService.getPaymentWithHistory("PAY-203");

        verify(paymentStatusHistoryRepository)
                .findByPaymentIdOrderByChangedAt(203L);
    }

    @Test
    void createPaymentWithStatus_concurrentDuplicateIdempotencyKey_returnsExistingWithCreatedFalse() {
        Payment existing = new Payment();
        existing.setId(99L);
        existing.setPaymentReference("PAY-EXISTING-99");
        existing.setBillAmount(new BigDecimal("350.00"));
        existing.setFeeAmount(new BigDecimal("2.50"));
        existing.setStatus("Completed");
        existing.setService(billerService);

        when(paymentRepository.findByIdempotencyKeyAndCustomerEmail(IDEMPOTENCY_KEY, EMAIL))
                .thenReturn(Optional.empty())
                .thenReturn(Optional.of(existing));
        when(userRepository.findByEmail(EMAIL)).thenReturn(Optional.of(customer));
        lenient().when(walletRepository.findByUserId(1)).thenReturn(Optional.of(wallet));
        lenient().when(billerServiceRepository.findById(10)).thenReturn(Optional.of(billerService));
        when(promotionRepository.findFirstByBiller_IdAndIsEnabledTrueAndStartsAtLessThanEqualAndEndsAtGreaterThanEqual(
                eq(5), any(Instant.class), any(Instant.class)))
                .thenReturn(Optional.empty());
        when(feeService.calculateFee(any(FeeRule.class), eq(new BigDecimal("350.00"))))
                .thenReturn(new FeeBreakdown(
                        new BigDecimal("350.00"), new BigDecimal("2.50"), new BigDecimal("352.50")));
        when(paymentRepository.save(any(Payment.class)))
                .thenThrow(new DataIntegrityViolationException("Duplicate entry for idempotency_key"));

        PaymentCreationResult result =
                paymentService.createPaymentWithStatus(IDEMPOTENCY_KEY, request, EMAIL);

        assertFalse(result.created());
        assertEquals("PAY-EXISTING-99", result.response().paymentReference());
        assertEquals("Completed", result.response().status());
        verify(walletService, never()).holdFunds(anyLong(), any(), anyString());
        verify(billerGateway, never()).pay(any());
    }

    @Test
    void createPayment_customerSpoofingAgentId_throwsIllegalArgument() {
        customer.setRole(Role.CUSTOMER);
        when(paymentRepository.findByIdempotencyKeyAndCustomerEmail(IDEMPOTENCY_KEY, EMAIL))
                .thenReturn(Optional.empty());
        when(userRepository.findByEmail(EMAIL)).thenReturn(Optional.of(customer));

        PaymentRequest spoofedRequest = new PaymentRequest(
                10, new BigDecimal("350.00"), null, Map.of(100, "MTR-123"), 99
        );

        assertThrows(IllegalArgumentException.class,
                () -> paymentService.createPayment(IDEMPOTENCY_KEY, spoofedRequest, EMAIL));
        verify(walletService, never()).holdFunds(anyLong(), any(), anyString());
        verify(billerGateway, never()).pay(any());
    }

    @Test
    void createPayment_authenticatedAgentOnBehalfOfCustomer_linksAgentAndCalculatesCommission() {
        User agent = new User();
        agent.setUserId(77);
        agent.setEmail("agent@paylink.com");
        agent.setRole(Role.AGENT);

        when(paymentRepository.findByIdempotencyKeyAndCustomerEmail(IDEMPOTENCY_KEY, EMAIL))
                .thenReturn(Optional.empty());
        when(userRepository.findByEmail("agent@paylink.com")).thenReturn(Optional.of(agent));
        when(userRepository.findById(1)).thenReturn(Optional.of(customer));
        lenient().when(walletRepository.findByUserId(1)).thenReturn(Optional.of(wallet));
        lenient().when(billerServiceRepository.findById(10)).thenReturn(Optional.of(billerService));
        when(promotionRepository.findFirstByBiller_IdAndIsEnabledTrueAndStartsAtLessThanEqualAndEndsAtGreaterThanEqual(
                eq(5), any(Instant.class), any(Instant.class)))
                .thenReturn(Optional.empty());
        when(feeService.calculateFee(any(FeeRule.class), eq(new BigDecimal("350.00"))))
                .thenReturn(new FeeBreakdown(
                        new BigDecimal("350.00"), new BigDecimal("2.50"), new BigDecimal("352.50")));
        when(serviceInputFieldRepository.findById(100))
                .thenReturn(Optional.of(billerService.getInputFields().get(0)));
        when(paymentInputValueRepository.save(any(PaymentInputValue.class))).thenAnswer(invocation -> {
            PaymentInputValue inputValue = invocation.getArgument(0);
            savedInputValues.put(inputValue.getServiceInputField().getFieldKey(), inputValue.getValue());
            return inputValue;
        });
        when(paymentInputValueRepository.findByPayment_IdAndServiceInputField_FieldKey(
                anyLong(), anyString())).thenAnswer(invocation -> {
            String value = savedInputValues.get(invocation.getArgument(1));
            if (value == null) {
                return Optional.empty();
            }
            PaymentInputValue inputValue = new PaymentInputValue();
            inputValue.setValue(value);
            return Optional.of(inputValue);
        });
        when(paymentRepository.save(any(Payment.class))).thenAnswer(invocation -> {
            Payment p = invocation.getArgument(0);
            if (p.getId() == null) {
                p.setId(100L);
            }
            savedPayments.put(p.getPaymentReference(), p);
            return p;
        });
        when(paymentRepository.findByPaymentReferenceForUpdate(anyString())).thenAnswer(invocation ->
                Optional.ofNullable(savedPayments.get(invocation.getArgument(0))));
        when(billerGateway.pay(any(BillerPayRequest.class))).thenAnswer(invocation ->
                verifiedResponse(invocation.getArgument(0), "SUCCESS"));

        PaymentRequest agentRequest = new PaymentRequest(
                10, new BigDecimal("350.00"), null, Map.of(100, "MTR-123"), null, 1
        );

        PaymentResponse result = paymentService.createPayment(
                IDEMPOTENCY_KEY, agentRequest, "agent@paylink.com");

        assertEquals("Completed", result.status());
        Payment saved = savedPayments.get(result.paymentReference());
        assertNotNull(saved.getAgent());
        assertEquals(77, saved.getAgent().getUserId());
        assertEquals(1, saved.getCustomer().getUserId());
        assertEquals(0, new BigDecimal("1.0000").compareTo(saved.getCommissionAmount()));
    }

    @Test
    void createPaymentWithStatus_agentRetryWithSameIdempotencyKey_returnsExistingCustomerPayment() {
        Payment existing = new Payment();
        existing.setId(88L);
        existing.setPaymentReference("PAY-AGENT-88");
        existing.setBillAmount(new BigDecimal("350.00"));
        existing.setFeeAmount(new BigDecimal("2.50"));
        existing.setStatus("Completed");
        existing.setService(billerService);

        when(userRepository.findById(1)).thenReturn(Optional.of(customer));
        when(paymentRepository.findByIdempotencyKeyAndCustomerEmail(IDEMPOTENCY_KEY, EMAIL))
                .thenReturn(Optional.of(existing));

        PaymentRequest agentRequest = new PaymentRequest(
                10, new BigDecimal("350.00"), null, Map.of(100, "MTR-123"), null, 1
        );

        PaymentCreationResult result = paymentService.createPaymentWithStatus(
                IDEMPOTENCY_KEY, agentRequest, "agent@paylink.com");

        assertFalse(result.created());
        assertEquals("PAY-AGENT-88", result.response().paymentReference());
        verify(walletService, never()).holdFunds(anyLong(), any(), anyString());
        verify(billerGateway, never()).pay(any());
    }

    @Test
    void createPaymentSendsBillerRequiredInputToEachRealAdapter() throws IOException {
        stubCommonHappySetup();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        AtomicReference<String> electroBody = new AtomicReference<>();
        AtomicReference<String> aquaBody = new AtomicReference<>();
        AtomicReference<String> topUpBody = new AtomicReference<>();
        server.createContext("/api/v2/payments", exchange -> {
            String body = readBody(exchange);
            electroBody.set(body);
            String transactionRef = body.split("\"transaction_ref\":\"")[1].split("\"")[0];
            String meterId = body.split("\"meter_id\":\"")[1].split("\"")[0];
            String amountPiasters = body.split("\"amount_piasters\":")[1].split("[,}]")[0];
            sendResponse(exchange, 200, "application/json",
                    "{\"transaction_ref\":\"" + transactionRef + "\",\"meter_id\":\""
                            + meterId + "\",\"amount_piasters\":" + amountPiasters
                            + ",\"currency\":\"EGP\",\"status\":\"SUCCESS\",\"message\":\"paid\"}");
        });
        server.createContext("/ws/water", exchange -> {
            String body = readBody(exchange);
            aquaBody.set(body);
            String paymentRef = extractXmlValue(body, "paymentRef");
            String billId = extractXmlValue(body, "billId");
            String amount = extractXmlValue(body, "amount");
            sendResponse(exchange, 200, "application/xml",
                    "<soap:Envelope xmlns:soap=\"http://schemas.xmlsoap.org/soap/envelope/\">"
                            + "<soap:Body><PayWaterBillResponse><paymentRef>" + paymentRef
                            + "</paymentRef><billId>" + billId + "</billId><amount>" + amount
                            + "</amount><currency>EGP</currency><status>PAID</status>"
                            + "<message>paid</message></PayWaterBillResponse></soap:Body></soap:Envelope>");
        });
        server.createContext("/api/v1/topups", exchange -> {
            topUpBody.set(readBody(exchange));
            sendResponse(exchange, 202, "application/json", """
                    {"paymentRef":"PAY-REF","status":"PENDING",
                     "message":"accepted","callbackDelivered":false}
                    """);
        });
        server.start();

        String baseUrl = "http://127.0.0.1:" + server.getAddress().getPort();
        BillerGateway actualGateway = new BillerGatewayImpl(new BillerAdapterFactory(List.of(
                new ElectroCoAdapter(baseUrl, "test-electroco-secret", RestClient.create()),
                new AquaCoAdapter(baseUrl, RestClient.create()),
                new TopUpNetAdapter(baseUrl, "test-api-secret",
                        RestClient.create())
        )));
        PaymentService service = new PaymentService(
                paymentRepository,
                paymentInputValueRepository,
                outboxEventRepository,
                paymentStatusHistoryRepository,
                fraudService,
                walletService,
                userRepository,
                walletRepository,
                billerServiceRepository,
                promotionRepository,
                actualGateway,
                feeService,
                agentCommissionCalculator,
                serviceInputFieldRepository,
                objectMapper
        );

        Biller biller = billerService.getBiller();
        ServiceInputField field = billerService.getInputFields().get(0);
        biller.setCode("ELECTROCO");
        field.setFieldKey("meter_number");
        PaymentResponse electroResult = service.createPayment(
                "electro-input",
                new PaymentRequest(10, new BigDecimal("350.00"), null,
                        Map.of(100, "MTR-123")),
                EMAIL
        );
        assertEquals("Completed", electroResult.status());
        assertTrue(electroBody.get().contains("\"meter_id\":\"MTR-123\""));
        assertTrue(electroBody.get().contains("\"amount_piasters\":35000"));

        biller.setCode("AQUACO");
        field.setFieldKey("billId");
        PaymentResponse aquaResult = service.createPayment(
                "aqua-input",
                new PaymentRequest(10, new BigDecimal("350.00"), null,
                        Map.of(100, "AQ-BILL-123")),
                EMAIL
        );
        assertEquals("Completed", aquaResult.status());
        assertTrue(aquaBody.get().contains("<billId>AQ-BILL-123</billId>"));

        biller.setCode("TOPUPNET");
        field.setFieldKey("phone_number");
        PaymentResponse topUpResult = service.createPayment(
                "topup-input",
                new PaymentRequest(10, new BigDecimal("350.00"), null,
                        Map.of(100, " 01012345678 ")),
                EMAIL
        );
        assertEquals("SentToBiller", topUpResult.status());
        assertTrue(topUpBody.get().contains("\"phoneNumber\":\"01012345678\""));
        assertEquals("01012345678", savedInputValues.get("phone_number"));
        server.stop(0);
    }

    private static String readBody(HttpExchange exchange) throws IOException {
        return new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
    }

    private static void sendResponse(
            HttpExchange exchange,
            int status,
            String contentType,
            String body
    ) throws IOException {
        byte[] response = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", contentType);
        exchange.sendResponseHeaders(status, response.length);
        exchange.getResponseBody().write(response);
        exchange.close();
    }

    private Payment createLookupPayment(Long id, String reference) {
        Payment payment = new Payment();
        payment.setId(id);
        payment.setPaymentReference(reference);
        payment.setStatus("Completed");
        payment.setBillAmount(new BigDecimal("50.00"));
        payment.setFeeAmount(new BigDecimal("2.50"));
        payment.setCreatedAt(Instant.now());

        return payment;
    }

    private PaymentStatusHistory createLookupHistory(
            String fromStatus,
            String toStatus,
            String trigger,
            User changedBy) {

        PaymentStatusHistory history = new PaymentStatusHistory();
        history.setFromStatus(fromStatus);
        history.setToStatus(toStatus);
        history.setTrigger(trigger);
        history.setChangedBy(changedBy);
        history.setChangedAt(Instant.now());

        return history;
    }


    @Test
    void createPayment_validPromotion_appliesZeroFee() {
        stubCommonHappySetup();

        Instant now = Instant.now();

        Promotion promotion = new Promotion();
        promotion.setBiller(billerService.getBiller());
        promotion.setIsEnabled(true);
        promotion.setStartsAt(now.minusSeconds(3600));
        promotion.setEndsAt(now.plusSeconds(3600));

        PaymentRequest promotionRequest = new PaymentRequest(
                10,
                new BigDecimal("350.00"),
                null,
                Map.of(100, "MTR-1001")
        );

        when(promotionRepository
                .findFirstByBiller_IdAndIsEnabledTrueAndStartsAtLessThanEqualAndEndsAtGreaterThanEqual(
                        eq(billerService.getBiller().getId()),
                        any(Instant.class),
                        any(Instant.class)
                ))
                .thenReturn(Optional.of(promotion));

        when(billerGateway.pay(any(BillerPayRequest.class))).thenAnswer(invocation ->
                verifiedResponse(invocation.getArgument(0), "SUCCESS"));

        PaymentResponse result = paymentService.createPayment(
                IDEMPOTENCY_KEY,
                promotionRequest,
                EMAIL
        );

        assertEquals("Completed", result.status());

        verify(walletService).holdFunds(
                eq(1L),
                eq(new BigDecimal("350.00")),
                anyString()
        );

        verify(walletService).captureHold(anyString());

        verify(paymentRepository, atLeastOnce()).save(argThat(payment ->
                payment.getFeeAmount().compareTo(BigDecimal.ZERO) == 0
        ));
    }

    private BillerPayResponse verifiedResponse(BillerPayRequest request, String status) {
        return new BillerPayResponse(
                status,
                request.paymentReference(),
                "provider response",
                request.customerReference(),
                request.amount(),
                request.currency()
        );
    }

    private String extractXmlValue(String xml, String tagName) {
        return xml.split("<" + tagName + ">")[1].split("</" + tagName + ">")[0];
    }
}