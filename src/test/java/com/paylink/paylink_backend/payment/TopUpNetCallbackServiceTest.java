package com.paylink.paylink_backend.payment.service;

import com.paylink.paylink_backend.common.entity.Biller;
import com.paylink.paylink_backend.common.entity.BillerService;
import com.paylink.paylink_backend.common.entity.OutboxEvent;
import com.paylink.paylink_backend.common.entity.Payment;
import com.paylink.paylink_backend.common.entity.PaymentStatusHistory;
import com.paylink.paylink_backend.common.entity.User;
import com.paylink.paylink_backend.common.exception.ResourceNotFoundException;
import com.paylink.paylink_backend.fraud.repository.SystemConfigRepository;
import com.paylink.paylink_backend.payment.dtos.TopUpNetCallbackRequest;
import com.paylink.paylink_backend.payment.dtos.TopUpNetCallbackResponse;
import com.paylink.paylink_backend.payment.repository.CallbackEventRepository;
import com.paylink.paylink_backend.payment.repository.OutboxEventRepository;
import com.paylink.paylink_backend.payment.repository.PaymentRepository;
import com.paylink.paylink_backend.payment.repository.PaymentStatusHistoryRepository;
import com.paylink.paylink_backend.wallet.WalletService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class TopUpNetCallbackServiceTest {

    @Mock
    private PaymentRepository paymentRepository;
    @Mock
    private CallbackEventRepository callbackEventRepository;
    @Mock
    private PaymentStatusHistoryRepository paymentStatusHistoryRepository;
    @Mock
    private OutboxEventRepository outboxEventRepository;
    @Mock
    private SystemConfigRepository systemConfigRepository;
    @Mock
    private WalletService walletService;

    private TopUpNetCallbackService service;

    @BeforeEach
    void setUp() {
        service = new TopUpNetCallbackService(
                paymentRepository,
                callbackEventRepository,
                paymentStatusHistoryRepository,
                outboxEventRepository,
                systemConfigRepository,
                walletService,
                new ObjectMapper()
        );
    }

    @Test
    void handleCallback_whenSuccessWithAgent_completesCapturesHoldAndCalculatesCommission() {
        Payment payment = buildPayment("PAY-TOPUP-1", "SentToBiller", "TOPUPNET", true);
        when(paymentRepository.findByPaymentReferenceForUpdate("PAY-TOPUP-1"))
                .thenReturn(Optional.of(payment));
        when(callbackEventRepository.insertIfAbsent(3, "PAY-TOPUP-1:SUCCESS", "DERIVED"))
                .thenReturn(1);
        when(systemConfigRepository.findById("commission.agent_rate"))
                .thenReturn(Optional.empty());

        TopUpNetCallbackRequest request = new TopUpNetCallbackRequest(
                "PAY-TOPUP-1", "01012345678", "VODAFONE",
                new BigDecimal("100.00"), "EGP", "success",
                null, Instant.now(), "TOPUP-REF-1", null
        );

        TopUpNetCallbackResponse response = service.handleCallback(request);

        assertFalse(response.duplicate());
        assertEquals("Completed", response.status());
        assertEquals("Completed", payment.getStatus());
        assertEquals("TOPUP-REF-1", payment.getBillerReference());
        assertNull(payment.getNextActionAt());
        assertEquals(0, new BigDecimal("0.40").compareTo(payment.getCommissionRate()));
        assertEquals(0, new BigDecimal("0.6000").compareTo(payment.getCommissionAmount()));

        verify(walletService).captureHold("PAY-TOPUP-1");
        verify(walletService, never()).releaseHold(anyString());
        verify(paymentStatusHistoryRepository, times(1)).save(any(PaymentStatusHistory.class));

        ArgumentCaptor<OutboxEvent> outboxCaptor = ArgumentCaptor.forClass(OutboxEvent.class);
        verify(outboxEventRepository).save(outboxCaptor.capture());
        assertEquals("PAYMENT_COMPLETED", outboxCaptor.getValue().getEventType());
    }

    @Test
    void handleCallback_whenFailedFromUnknown_refundsAndReleasesHold() {
        Payment payment = buildPayment("PAY-TOPUP-2", "Unknown", "TOPUPNET", false);
        payment.setNextActionAt(Instant.now().plusSeconds(60));
        when(paymentRepository.findByPaymentReferenceForUpdate("PAY-TOPUP-2"))
                .thenReturn(Optional.of(payment));
        when(callbackEventRepository.insertIfAbsent(3, "EVT-99", "BILLER_EVENT_ID"))
                .thenReturn(1);

        TopUpNetCallbackRequest request = new TopUpNetCallbackRequest(
                "PAY-TOPUP-2", "01012345678", "VODAFONE",
                new BigDecimal("100.00"), "EGP", "failed",
                "Simulated carrier failure", Instant.now(), null, "EVT-99"
        );

        TopUpNetCallbackResponse response = service.handleCallback(request);

        assertFalse(response.duplicate());
        assertEquals("Refunded", response.status());
        assertEquals("Refunded", payment.getStatus());
        assertEquals("BILLER_REFUSED", payment.getFailureCode());
        assertEquals("Simulated carrier failure", payment.getFailureMessage());
        assertNull(payment.getNextActionAt());

        verify(walletService).releaseHold("PAY-TOPUP-2");
        verify(walletService, never()).captureHold(anyString());
        verify(paymentStatusHistoryRepository, times(2)).save(any(PaymentStatusHistory.class));

        ArgumentCaptor<OutboxEvent> outboxCaptor = ArgumentCaptor.forClass(OutboxEvent.class);
        verify(outboxEventRepository).save(outboxCaptor.capture());
        assertEquals("PAYMENT_FAILED", outboxCaptor.getValue().getEventType());
    }

    @Test
    void handleCallback_whenDuplicateEventKey_ignoresGracefullyWithZeroSideEffects() {
        Payment payment = buildPayment("PAY-TOPUP-3", "Completed", "TOPUPNET", false);
        when(paymentRepository.findByPaymentReferenceForUpdate("PAY-TOPUP-3"))
                .thenReturn(Optional.of(payment));
        when(callbackEventRepository.insertIfAbsent(3, "PAY-TOPUP-3:SUCCESS", "DERIVED"))
                .thenReturn(0);

        TopUpNetCallbackRequest request = new TopUpNetCallbackRequest(
                "PAY-TOPUP-3", "01012345678", "VODAFONE",
                new BigDecimal("100.00"), "EGP", "success",
                null, Instant.now(), null, null
        );

        TopUpNetCallbackResponse response = service.handleCallback(request);

        assertTrue(response.duplicate());
        assertEquals("Completed", response.status());
        verify(walletService, never()).captureHold(anyString());
        verify(walletService, never()).releaseHold(anyString());
        verify(paymentRepository, never()).save(any());
        verify(paymentStatusHistoryRepository, never()).save(any());
        verify(outboxEventRepository, never()).save(any());
    }

    @Test
    void handleCallback_whenAlreadyInTerminalState_ignoresLateCallbackWithZeroSideEffects() {
        Payment payment = buildPayment("PAY-TOPUP-4", "Completed", "TOPUPNET", false);
        when(paymentRepository.findByPaymentReferenceForUpdate("PAY-TOPUP-4"))
                .thenReturn(Optional.of(payment));
        when(callbackEventRepository.insertIfAbsent(3, "PAY-TOPUP-4:FAILED", "DERIVED"))
                .thenReturn(1);

        TopUpNetCallbackRequest request = new TopUpNetCallbackRequest(
                "PAY-TOPUP-4", "01012345678", "VODAFONE",
                new BigDecimal("100.00"), "EGP", "failed",
                "Late failure", Instant.now(), null, null
        );

        TopUpNetCallbackResponse response = service.handleCallback(request);

        assertTrue(response.duplicate());
        assertEquals("Completed", response.status());
        verify(walletService, never()).captureHold(anyString());
        verify(walletService, never()).releaseHold(anyString());
        verify(paymentRepository, never()).save(any());
        verify(paymentStatusHistoryRepository, never()).save(any());
        verify(outboxEventRepository, never()).save(any());
    }

    @Test
    void handleCallback_whenUnknownPaymentReference_throwsResourceNotFound() {
        when(paymentRepository.findByPaymentReferenceForUpdate("PAY-MISSING"))
                .thenReturn(Optional.empty());

        TopUpNetCallbackRequest request = new TopUpNetCallbackRequest(
                "PAY-MISSING", null, null, null, null, "success",
                null, null, null, null
        );

        assertThrows(ResourceNotFoundException.class, () -> service.handleCallback(request));
        verify(callbackEventRepository, never()).insertIfAbsent(anyInt(), anyString(), anyString());
    }

    @Test
    void handleCallback_whenInvalidStatus_throwsIllegalArgument() {
        TopUpNetCallbackRequest request = new TopUpNetCallbackRequest(
                "PAY-TOPUP-5", null, null, null, null, "pending",
                null, null, null, null
        );

        assertThrows(IllegalArgumentException.class, () -> service.handleCallback(request));
        verify(paymentRepository, never()).findByPaymentReferenceForUpdate(anyString());
    }

    @Test
    void handleCallback_whenPaymentBelongsToOtherBiller_throwsIllegalArgument() {
        Payment payment = buildPayment("PAY-ELEC-1", "SentToBiller", "ELECTROCO", false);
        when(paymentRepository.findByPaymentReferenceForUpdate("PAY-ELEC-1"))
                .thenReturn(Optional.of(payment));

        TopUpNetCallbackRequest request = new TopUpNetCallbackRequest(
                "PAY-ELEC-1", null, null, null, null, "success",
                null, null, null, null
        );

        assertThrows(IllegalArgumentException.class, () -> service.handleCallback(request));
        verify(callbackEventRepository, never()).insertIfAbsent(anyInt(), anyString(), anyString());
    }

    private Payment buildPayment(String ref, String status, String billerCode, boolean withAgent) {
        User customer = new User();
        customer.setUserId(10);

        Biller biller = new Biller();
        biller.setId(3);
        biller.setCode(billerCode);

        BillerService billerService = new BillerService();
        billerService.setId(3);
        billerService.setBiller(biller);

        Payment payment = new Payment();
        payment.setId(100L);
        payment.setCustomer(customer);
        if (withAgent) {
            User agent = new User();
            agent.setUserId(20);
            payment.setAgent(agent);
        }
        payment.setService(billerService);
        payment.setPaymentReference(ref);
        payment.setBillAmount(new BigDecimal("100.00"));
        payment.setFeeAmount(new BigDecimal("1.5000"));
        payment.setStatus(status);
        payment.setRetryCount(0);
        return payment;
    }
}