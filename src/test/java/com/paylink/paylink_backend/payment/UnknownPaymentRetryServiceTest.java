package com.paylink.paylink_backend.payment;

import com.paylink.paylink_backend.common.entity.Biller;
import com.paylink.paylink_backend.integration.BillerAdapter.BillerPayResponse;
import com.paylink.paylink_backend.common.entity.BillerService;
import com.paylink.paylink_backend.common.entity.OutboxEvent;
import com.paylink.paylink_backend.common.entity.Payment;
import com.paylink.paylink_backend.common.entity.PaymentInputValue;
import com.paylink.paylink_backend.common.entity.PaymentStatusHistory;
import com.paylink.paylink_backend.common.entity.User;
import com.paylink.paylink_backend.common.repository.SystemConfigRepository;
import com.paylink.paylink_backend.common.entity.Wallet;
import com.paylink.paylink_backend.integration.BillerAdapter;
import com.paylink.paylink_backend.integration.BillerGateway;
import com.paylink.paylink_backend.integration.BillerAdapterFactory;
import com.paylink.paylink_backend.integration.BillerGatewayImpl;
import com.paylink.paylink_backend.integration.ElectroCoAdapter;
import com.paylink.paylink_backend.payment.repository.BillerQueryInfo;
import com.paylink.paylink_backend.payment.repository.OutboxEventRepository;
import com.paylink.paylink_backend.payment.repository.PaymentInputValueRepository;
import com.paylink.paylink_backend.payment.repository.PaymentRepository;
import com.paylink.paylink_backend.payment.repository.PaymentStatusHistoryRepository;
import com.paylink.paylink_backend.payment.service.AgentCommissionCalculator;
import com.paylink.paylink_backend.payment.service.UnknownPaymentRetryService;
import com.paylink.paylink_backend.wallet.WalletService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class UnknownPaymentRetryServiceTest {

    @Mock
    private BillerGateway billerGateway;
    @Mock
    private PaymentRepository paymentRepository;
    @Mock
    private PaymentInputValueRepository paymentInputValueRepository;
    @Mock
    private PaymentStatusHistoryRepository paymentStatusHistoryRepository;
    @Mock
    private OutboxEventRepository outboxEventRepository;
    @Mock
    private SystemConfigRepository systemConfigRepository;
    @Mock
    private WalletService walletService;

    private ObjectMapper objectMapper;
    private UnknownPaymentRetryService retryService;

    @BeforeEach
    void setUp() {
        objectMapper = JsonMapper.builder().build();
        retryService = new UnknownPaymentRetryService(
                billerGateway,
                paymentRepository,
                paymentInputValueRepository,
                paymentStatusHistoryRepository,
                outboxEventRepository,
                systemConfigRepository,
                new AgentCommissionCalculator(systemConfigRepository),
                walletService,
                objectMapper
        );
    }

    @Test
    void queryBiller_whenUnknown_callsBillerWithPaymentReference() {
        BillerAdapter.BillerPayResponse expected = mock(BillerAdapter.BillerPayResponse.class);
        when(paymentRepository.findQueryInfo(1L))
                .thenReturn(Optional.of(new BillerQueryInfo("PAY-REF-1", "ELECTROCO")));
        when(billerGateway.queryStatus("ELECTROCO", "PAY-REF-1")).thenReturn(expected);

        BillerAdapter.BillerPayResponse actual = retryService.queryBiller(1L);

        assertSame(expected, actual);
        verify(billerGateway).queryStatus("ELECTROCO", "PAY-REF-1");
    }

    @Test
    void queryBiller_whenBillerThrows_returnsNull() {
        when(paymentRepository.findQueryInfo(1L))
                .thenReturn(Optional.of(new BillerQueryInfo("PAY-REF-1", "ELECTROCO")));
        when(billerGateway.queryStatus("ELECTROCO", "PAY-REF-1")).thenThrow(new RuntimeException("Timeout"));

        assertNull(retryService.queryBiller(1L));
    }

    @Test
    void queryBiller_whenQueryInfoEmpty_returnsNullWithoutCallingBiller() {
        when(paymentRepository.findQueryInfo(1L)).thenReturn(Optional.empty());

        assertNull(retryService.queryBiller(1L));
        verifyNoInteractions(billerGateway);
    }

    @Test
    void applyResult_whenBillerReturnsSuccess_completesPaymentCapturesHoldAndRecordsOutbox() {
        Payment payment = buildUnknownPayment(1L, 0);
        BillerAdapter.BillerPayResponse response = mock(BillerAdapter.BillerPayResponse.class);
        stubVerifiedResponse(response, payment, "SUCCESS");
        when(paymentRepository.findByIdForUpdate(1L)).thenReturn(Optional.of(payment));

        retryService.applyResult(1L, response);

        assertEquals("Completed", payment.getStatus());
        assertEquals(payment.getPaymentReference(), payment.getBillerReference());
        assertNull(payment.getNextActionAt());

        verify(walletService).captureHold("PAY-REF-1");
        verify(walletService, never()).releaseHold(any());
        verify(paymentStatusHistoryRepository).save(any(PaymentStatusHistory.class));

        ArgumentCaptor<OutboxEvent> outboxCaptor = ArgumentCaptor.forClass(OutboxEvent.class);
        verify(outboxEventRepository).save(outboxCaptor.capture());
        assertEquals("PAYMENT_COMPLETED", outboxCaptor.getValue().getEventType());
        assertTrue(outboxCaptor.getValue().getPayload().contains(payment.getPaymentReference()));
    }

    @Test
    void applyResult_whenBillerReturnsFailed_failsAndRefundsPaymentReleasesHoldAndRecordsOutbox() {
        Payment payment = buildUnknownPayment(2L, 0);
        BillerAdapter.BillerPayResponse response = mock(BillerAdapter.BillerPayResponse.class);
        stubVerifiedResponse(response, payment, "FAILED");
        when(paymentRepository.findByIdForUpdate(2L)).thenReturn(Optional.of(payment));

        retryService.applyResult(2L, response);

        assertEquals("Refunded", payment.getStatus());
        assertEquals("BILLER_REFUSED", payment.getFailureCode());
        assertNull(payment.getNextActionAt());

        verify(walletService).releaseHold("PAY-REF-2");
        verify(walletService, never()).captureHold(any());
        verify(paymentStatusHistoryRepository, times(2)).save(any(PaymentStatusHistory.class));

        ArgumentCaptor<OutboxEvent> outboxCaptor = ArgumentCaptor.forClass(OutboxEvent.class);
        verify(outboxEventRepository).save(outboxCaptor.capture());
        assertEquals("PAYMENT_FAILED", outboxCaptor.getValue().getEventType());
        assertTrue(outboxCaptor.getValue().getPayload().contains("BILLER_REFUSED"));
    }

    @Test
    void applyResult_whenStillUnknown_schedulesExactDeltaBackoff() {
        when(systemConfigRepository.findById(any())).thenReturn(Optional.empty()); // defaults: max=3, offsets=[1,5,15] -> deltas [4, 10]

        // Attempt 1 (retryCount 0 -> 1): delta = 5 - 1 = 4 minutes
        Payment attempt1 = buildUnknownPayment(3L, 0);
        when(paymentRepository.findByIdForUpdate(3L)).thenReturn(Optional.of(attempt1));
        Instant before1 = Instant.now();

        retryService.applyResult(3L, null);

        assertEquals("Unknown", attempt1.getStatus());
        assertEquals(1, attempt1.getRetryCount());
        long seconds1 = Duration.between(before1, attempt1.getNextActionAt()).getSeconds();
        assertTrue(seconds1 >= 238 && seconds1 <= 245, "Expected ~4 minutes (240s), got " + seconds1);

        // Attempt 2 (retryCount 1 -> 2): delta = 15 - 5 = 10 minutes
        Payment attempt2 = buildUnknownPayment(3L, 1);
        when(paymentRepository.findByIdForUpdate(3L)).thenReturn(Optional.of(attempt2));
        Instant before2 = Instant.now();

        retryService.applyResult(3L, null);

        assertEquals("Unknown", attempt2.getStatus());
        assertEquals(2, attempt2.getRetryCount());
        long seconds2 = Duration.between(before2, attempt2.getNextActionAt()).getSeconds();
        assertTrue(seconds2 >= 598 && seconds2 <= 605, "Expected ~10 minutes (600s), got " + seconds2);
    }

    @Test
    void applyResult_whenBillerReturnsPendingOrNotFound_staysUnknownAndSchedulesRetry() {
        when(systemConfigRepository.findById(any())).thenReturn(Optional.empty());

        for (String status : new String[]{"PENDING", "NOT_FOUND"}) {
            Payment payment = buildUnknownPayment(6L, 0);
            BillerAdapter.BillerPayResponse response = mock(BillerAdapter.BillerPayResponse.class);
            when(response.status()).thenReturn(status);
            when(paymentRepository.findByIdForUpdate(6L)).thenReturn(Optional.of(payment));

            retryService.applyResult(6L, response);

            assertEquals("Unknown", payment.getStatus());
            assertEquals(1, payment.getRetryCount());
            assertNotNull(payment.getNextActionAt());
        }

        verify(walletService, never()).captureHold(any());
        verify(walletService, never()).releaseHold(any());
        verify(outboxEventRepository, never()).save(any());
    }

    @Test
    void applyResult_whenTerminalPayloadDoesNotMatchStoredPayment_keepsHoldUnknown() {
        Payment payment = buildUnknownPayment(12L, 0);
        BillerAdapter.BillerPayResponse response = mock(BillerAdapter.BillerPayResponse.class);
        when(response.status()).thenReturn("SUCCESS");
        when(response.billerReference()).thenReturn(payment.getPaymentReference());
        when(response.amount()).thenReturn(new BigDecimal("101.00"));
        PaymentInputValue input = new PaymentInputValue();
        input.setValue("MTR-TEST");
        when(paymentInputValueRepository.findByPayment_IdAndServiceInputField_FieldKey(
                payment.getId(), "meter_number"
        )).thenReturn(Optional.of(input));
        when(paymentRepository.findByIdForUpdate(12L)).thenReturn(Optional.of(payment));
        when(systemConfigRepository.findById(any())).thenReturn(Optional.empty());

        retryService.applyResult(12L, response);

        assertEquals("Unknown", payment.getStatus());
        assertEquals(1, payment.getRetryCount());
        verify(walletService, never()).captureHold(any());
        verify(walletService, never()).releaseHold(any());
    }

    @Test
    void twelveSecondBillerResponseLeavesPaymentUnknownWithoutReleasingHold() throws IOException {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/v2/payments", exchange -> {
            try {
                Thread.sleep(12_000);
                byte[] body = """
                        {"transaction_ref":"PAY-REF-11","status":"SUCCESS","message":"paid"}
                        """.getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, body.length);
                exchange.getResponseBody().write(body);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
            } finally {
                exchange.close();
            }
        });
        server.start();

        BillerGateway actualGateway = new BillerGatewayImpl(new BillerAdapterFactory(List.of(
                new ElectroCoAdapter("http://127.0.0.1:" + server.getAddress().getPort(),
                        "test-electroco-secret")
        )));
        UnknownPaymentRetryService service = new UnknownPaymentRetryService(
                actualGateway,
                paymentRepository,
                paymentInputValueRepository,
                paymentStatusHistoryRepository,
                outboxEventRepository,
                systemConfigRepository,
                new AgentCommissionCalculator(systemConfigRepository),
                walletService,
                objectMapper
        );
        Payment payment = buildUnknownPayment(11L, 0);
        when(paymentRepository.findQueryInfo(11L))
                .thenReturn(Optional.of(new BillerQueryInfo("PAY-REF-11", "ELECTROCO")));
        when(paymentRepository.findByIdForUpdate(11L)).thenReturn(Optional.of(payment));
        when(systemConfigRepository.findById(any())).thenReturn(Optional.empty());

        try {
            BillerAdapter.BillerPayResponse response = service.queryBiller(11L);
            assertEquals("UNKNOWN", response.status());
            service.applyResult(11L, response);
        } finally {
            server.stop(0);
        }

        assertEquals("Unknown", payment.getStatus());
        assertEquals(1, payment.getRetryCount());
        verify(walletService, never()).releaseHold("PAY-REF-11");
        verify(walletService, never()).captureHold("PAY-REF-11");
    }

    @Test
    void applyResult_whenStillUnknownAtMaxAttempts_clearsNextActionAtAndDoesNotReleaseHold() {
        Payment payment = buildUnknownPayment(4L, 2); // Attempt 3 (max_attempts = 3)
        when(paymentRepository.findByIdForUpdate(4L)).thenReturn(Optional.of(payment));
        when(systemConfigRepository.findById(any())).thenReturn(Optional.empty());

        retryService.applyResult(4L, null);

        assertEquals("Unknown", payment.getStatus());
        assertEquals(3, payment.getRetryCount());
        assertNull(payment.getNextActionAt());

        verify(walletService, never()).captureHold(any());
        verify(walletService, never()).releaseHold(any());
        verify(outboxEventRepository, never()).save(any());
        verify(paymentRepository).save(payment);
    }

    @Test
    void applyResult_whenWalletThrows_propagatesAndRecordFailedAttemptIncrementsRetry() {
        Payment payment = buildUnknownPayment(7L, 0);
        BillerAdapter.BillerPayResponse response = mock(BillerAdapter.BillerPayResponse.class);
        stubVerifiedResponse(response, payment, "FAILED");
        when(paymentRepository.findByIdForUpdate(7L)).thenReturn(Optional.of(payment));
        doThrow(new RuntimeException("Wallet unavailable")).when(walletService).releaseHold("PAY-REF-7");

        assertThrows(RuntimeException.class, () -> retryService.applyResult(7L, response));

        // Simulate worker catch block calling recordFailedAttempt in a new transaction on the rolled-back Unknown payment
        Payment rolledBackPayment = buildUnknownPayment(7L, 0);
        when(paymentRepository.findByIdForUpdate(7L)).thenReturn(Optional.of(rolledBackPayment));
        when(systemConfigRepository.findById(any())).thenReturn(Optional.empty());

        retryService.recordFailedAttempt(7L);

        assertEquals("Unknown", rolledBackPayment.getStatus());
        assertEquals(1, rolledBackPayment.getRetryCount());
        assertNotNull(rolledBackPayment.getNextActionAt());
        verify(paymentRepository).save(rolledBackPayment);
    }

    @Test
    void applyResult_whenPaymentIsNoLongerUnknown_returnsQuietly() {
        Payment payment = buildUnknownPayment(5L, 0);
        payment.setStatus("Completed");
        when(paymentRepository.findByIdForUpdate(5L)).thenReturn(Optional.of(payment));

        retryService.applyResult(5L, mock(BillerAdapter.BillerPayResponse.class));

        verifyNoInteractions(walletService, outboxEventRepository, paymentStatusHistoryRepository);
        verify(paymentRepository, never()).save(any());
    }

    @Test
    void applyResult_whenAgentPaymentSucceeds_calculatesCommissionAndIncludesInOutbox() {
        Payment payment = buildUnknownPayment(8L, 0);
        User agent = new User();
        agent.setUserId(200);
        payment.setAgent(agent);

        BillerPayResponse response = mock(BillerPayResponse.class);
        stubVerifiedResponse(response, payment, "SUCCESS");
        when(paymentRepository.findByIdForUpdate(8L)).thenReturn(Optional.of(payment));

        retryService.applyResult(8L, response);

        assertEquals("Completed", payment.getStatus());
        assertEquals(new BigDecimal("0.40"), payment.getCommissionRate());
        assertEquals(new BigDecimal("2.0000"), payment.getCommissionAmount());

        verify(walletService).captureHold("PAY-REF-8");

        ArgumentCaptor<OutboxEvent> outboxCaptor = ArgumentCaptor.forClass(OutboxEvent.class);
        verify(outboxEventRepository).save(outboxCaptor.capture());
        assertEquals("PAYMENT_COMPLETED", outboxCaptor.getValue().getEventType());
        assertTrue(outboxCaptor.getValue().getPayload().contains("200"));
        assertTrue(outboxCaptor.getValue().getPayload().contains("2.0000"));
    }

    private Payment buildUnknownPayment(Long id, int retryCount) {
        Biller biller = new Biller();
        biller.setCode("ELECTROCO");

        BillerService service = new BillerService();
        service.setBiller(biller);

        User customer = new User();
        customer.setUserId(100);

        Payment payment = new Payment();
        payment.setId(id);
        payment.setPaymentReference("PAY-REF-" + id);
        payment.setStatus("Unknown");
        payment.setRetryCount(retryCount);
        payment.setNextActionAt(Instant.now().minusSeconds(60));
        payment.setBillAmount(new BigDecimal("100.00"));
        payment.setFeeAmount(new BigDecimal("5.00"));
        payment.setService(service);
        payment.setCustomer(customer);
        Wallet wallet = new Wallet();
        wallet.setCurrency("EGP");
        payment.setWallet(wallet);
        return payment;
    }

    private void stubVerifiedResponse(
            BillerAdapter.BillerPayResponse response,
            Payment payment,
            String status
    ) {
        when(response.status()).thenReturn(status);
        when(response.billerReference()).thenReturn(payment.getPaymentReference());
        when(response.amount()).thenReturn(payment.getBillAmount());
        when(response.customerReference()).thenReturn("MTR-TEST");
        when(response.currency()).thenReturn("EGP");
        PaymentInputValue input = new PaymentInputValue();
        input.setValue("MTR-TEST");
        when(paymentInputValueRepository.findByPayment_IdAndServiceInputField_FieldKey(
                payment.getId(), "meter_number"
        )).thenReturn(Optional.of(input));
    }
}