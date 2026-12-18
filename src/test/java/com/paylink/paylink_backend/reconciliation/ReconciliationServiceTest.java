package com.paylink.paylink_backend.reconciliation;

import com.paylink.paylink_backend.audit.AuditService;
import com.paylink.paylink_backend.common.entity.Biller;
import com.paylink.paylink_backend.common.entity.Payment;
import com.paylink.paylink_backend.common.entity.ReconciliationDifference;
import com.paylink.paylink_backend.common.entity.SettlementFile;
import com.paylink.paylink_backend.common.entity.SettlementRecord;
import com.paylink.paylink_backend.common.exception.DuplicateResourceException;
import com.paylink.paylink_backend.common.repository.BillerRepository;
import com.paylink.paylink_backend.common.repository.ReconciliationDifferenceRepository;
import com.paylink.paylink_backend.common.repository.SettlementFileRepository;
import com.paylink.paylink_backend.common.repository.SettlementRecordRepository;
import com.paylink.paylink_backend.payment.service.UnknownPaymentRetryService;
import com.paylink.paylink_backend.reconciliation.dtos.ReconciliationReportResponse;
import com.paylink.paylink_backend.reconciliation.dtos.RunReconciliationRequest;
import com.paylink.paylink_backend.reconciliation.dtos.SettlementRecordItemRequest;
import com.paylink.paylink_backend.reconciliation.repository.ReconciliationPaymentRepository;
import com.paylink.paylink_backend.reconciliation.service.ReconciliationService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ReconciliationServiceTest {

    @Mock
    private BillerRepository billerRepository;

    @Mock
    private SettlementFileRepository settlementFileRepository;

    @Mock
    private SettlementRecordRepository settlementRecordRepository;

    @Mock
    private ReconciliationDifferenceRepository differenceRepository;

    @Mock
    private ReconciliationPaymentRepository paymentRepository;

    @Mock
    private AuditService auditService;

    @Mock
    private UnknownPaymentRetryService unknownPaymentRetryService;

    @InjectMocks
    private ReconciliationService reconciliationService;

    private Biller biller;
    private LocalDate settlementDate;

    @BeforeEach
    void setUp() {
        biller = new Biller();
        biller.setId(1);
        biller.setCode("ELEC_CAIRO");
        biller.setName("Cairo Electricity");

        settlementDate = LocalDate.of(2026, 12, 8);

        lenient().when(settlementFileRepository.saveAndFlush(any(SettlementFile.class)))
                .thenAnswer(inv -> {
                    SettlementFile sf = inv.getArgument(0);
                    if (sf.getId() == null) {
                        sf.setId(10);
                    }
                    return sf;
                });

        AtomicLong recordSeq = new AtomicLong(100L);
        lenient().when(settlementRecordRepository.save(any(SettlementRecord.class)))
                .thenAnswer(inv -> {
                    SettlementRecord sr = inv.getArgument(0);
                    if (sr.getId() == null) {
                        sr.setId(recordSeq.getAndIncrement());
                    }
                    return sr;
                });

        AtomicLong diffSeq = new AtomicLong(500L);
        lenient().when(differenceRepository.save(any(ReconciliationDifference.class)))
                .thenAnswer(inv -> {
                    ReconciliationDifference diff = inv.getArgument(0);
                    if (diff.getId() == null) {
                        diff.setId(diffSeq.getAndIncrement());
                    }
                    return diff;
                });
    }

    private Payment buildPayment(Long id, String ref, String status, String amount) {
        Payment payment = new Payment();
        payment.setId(id);
        payment.setPaymentReference(ref);
        payment.setStatus(status);
        payment.setBillAmount(new BigDecimal(amount));
        payment.setFeeAmount(BigDecimal.ZERO);
        payment.setCreatedAt(Instant.parse("2026-12-08T10:00:00Z"));
        return payment;
    }

    @Test
    void runReconciliation_hardCase7_failedInPaylinkButSettledByBiller_flagsStatusMismatch() {
        Payment failedPayment = buildPayment(201L, "PAY-HC7-001", "Failed", "250.00");

        when(billerRepository.findById(1)).thenReturn(Optional.of(biller));
        when(settlementFileRepository.existsByBillerIdAndFileName(1, "elec_2026_12_08.csv"))
                .thenReturn(false);
        when(paymentRepository.findByPaymentReference("PAY-HC7-001"))
                .thenReturn(Optional.of(failedPayment));
        when(paymentRepository.findCompletedPaymentsForBillerBetween(eq(1), any(), any()))
                .thenReturn(List.of());

        RunReconciliationRequest request = new RunReconciliationRequest(
                1,
                settlementDate,
                "elec_2026_12_08.csv",
                List.of(new SettlementRecordItemRequest("PAY-HC7-001", new BigDecimal("250.00"), "COMPLETED"))
        );

        ReconciliationReportResponse report = reconciliationService.runReconciliation(request, 99L);

        assertEquals("DISCREPANCIES_FOUND", report.status());
        assertEquals(1, report.totalRecords());
        assertEquals(0, report.matchedCount());
        assertEquals(1, report.differenceCount());
        assertEquals(ReconciliationDifference.TYPE_STATUS_MISMATCH, report.discrepancies().get(0).differenceType());
        assertEquals("PAY-HC7-001", report.discrepancies().get(0).paymentReference());
        assertTrue(report.discrepancies().get(0).detail().contains("PayLink=Failed"));
    }

    @Test
    void runReconciliation_detectsAmountMismatchMissingInPaylinkAndMissingInSettlement() {
        Payment amountMismatchPayment = buildPayment(301L, "PAY-AMT-01", "Completed", "100.00");
        Payment missingInFilePayment = buildPayment(302L, "PAY-MIS-02", "Completed", "75.00");

        when(billerRepository.findById(1)).thenReturn(Optional.of(biller));
        when(settlementFileRepository.existsByBillerIdAndFileName(1, "elec_mixed.csv"))
                .thenReturn(false);
        when(paymentRepository.findByPaymentReference("PAY-AMT-01"))
                .thenReturn(Optional.of(amountMismatchPayment));
        when(paymentRepository.findByPaymentReference("PAY-GHOST-99"))
                .thenReturn(Optional.empty());
        when(paymentRepository.findCompletedPaymentsForBillerBetween(eq(1), any(), any()))
                .thenReturn(List.of(amountMismatchPayment, missingInFilePayment));

        RunReconciliationRequest request = new RunReconciliationRequest(
                1,
                settlementDate,
                "elec_mixed.csv",
                List.of(
                        new SettlementRecordItemRequest("PAY-AMT-01", new BigDecimal("120.00"), "COMPLETED"),
                        new SettlementRecordItemRequest("PAY-GHOST-99", new BigDecimal("50.00"), "COMPLETED")
                )
        );

        ReconciliationReportResponse report = reconciliationService.runReconciliation(request, 99L);

        assertEquals("DISCREPANCIES_FOUND", report.status());
        assertEquals(3, report.differenceCount());

        List<String> types = report.discrepancies().stream()
                .map(d -> d.differenceType())
                .toList();
        assertTrue(types.contains(ReconciliationDifference.TYPE_AMOUNT_MISMATCH));
        assertTrue(types.contains(ReconciliationDifference.TYPE_MISSING_IN_PAYLINK));
        assertTrue(types.contains(ReconciliationDifference.TYPE_MISSING_IN_SETTLEMENT));
    }

    @Test
    void runReconciliation_duplicateFile_throwsDuplicateResourceException() {
        when(billerRepository.findById(1)).thenReturn(Optional.of(biller));
        when(settlementFileRepository.existsByBillerIdAndFileName(1, "dup_file.csv"))
                .thenReturn(true);

        RunReconciliationRequest request = new RunReconciliationRequest(
                1,
                settlementDate,
                "dup_file.csv",
                List.of()
        );

        assertThrows(
                DuplicateResourceException.class,
                () -> reconciliationService.runReconciliation(request, 99L)
        );
        verify(settlementFileRepository, never()).saveAndFlush(any());
    }

    @Test
    void runReconciliation_duplicateLineInFile_flagsDuplicateEntry() {
        Payment completedPayment = buildPayment(401L, "PAY-DUP-01", "Completed", "150.00");

        when(billerRepository.findById(1)).thenReturn(Optional.of(biller));
        when(settlementFileRepository.existsByBillerIdAndFileName(1, "elec_dup_line.csv"))
                .thenReturn(false);
        when(paymentRepository.findByPaymentReference("PAY-DUP-01"))
                .thenReturn(Optional.of(completedPayment));
        when(paymentRepository.findCompletedPaymentsForBillerBetween(eq(1), any(), any()))
                .thenReturn(List.of(completedPayment));

        RunReconciliationRequest request = new RunReconciliationRequest(
                1,
                settlementDate,
                "elec_dup_line.csv",
                List.of(
                        new SettlementRecordItemRequest("PAY-DUP-01", new BigDecimal("150.00"), "COMPLETED"),
                        new SettlementRecordItemRequest("PAY-DUP-01", new BigDecimal("150.00"), "COMPLETED")
                )
        );

        ReconciliationReportResponse report = reconciliationService.runReconciliation(request, 99L);

        assertEquals("DISCREPANCIES_FOUND", report.status());
        assertEquals(2, report.totalRecords());
        assertEquals(1, report.matchedCount());
        assertEquals(1, report.differenceCount());
        assertEquals(ReconciliationDifference.TYPE_DUPLICATE_ENTRY, report.discrepancies().get(0).differenceType());
    }

    @Test
    void runReconciliation_unknownConfirmedInSettlement_resolvesCompletedWithoutDiscrepancy() {
        Payment unknownPayment = buildPayment(501L, "PAY-UNK-OK", "Unknown", "200.00");

        when(billerRepository.findById(1)).thenReturn(Optional.of(biller));
        when(settlementFileRepository.existsByBillerIdAndFileName(1, "elec_unk_ok.json"))
                .thenReturn(false);
        when(paymentRepository.findByPaymentReference("PAY-UNK-OK"))
                .thenReturn(Optional.of(unknownPayment));
        when(unknownPaymentRetryService.resolveFromSettlement(501L, true, null, "SETTLEMENT_CONFIRMED"))
                .thenReturn(true);
        when(paymentRepository.findCompletedPaymentsForBillerBetween(eq(1), any(), any()))
                .thenReturn(List.of());
        when(paymentRepository.findUnknownReadyForReconciliationBetween(eq(1), any(), any()))
                .thenReturn(List.of());

        RunReconciliationRequest request = new RunReconciliationRequest(
                1,
                settlementDate,
                "elec_unk_ok.json",
                List.of(new SettlementRecordItemRequest("PAY-UNK-OK", new BigDecimal("200.00"), "COMPLETED"))
        );

        ReconciliationReportResponse report = reconciliationService.runReconciliation(request, null);

        assertEquals("MATCHED", report.status());
        assertEquals(1, report.matchedCount());
        assertEquals(0, report.differenceCount());
        verify(unknownPaymentRetryService).resolveFromSettlement(501L, true, null, "SETTLEMENT_CONFIRMED");
    }

    @Test
    void runReconciliation_unknownRefusedInSettlement_resolvesFailedAndRefunded() {
        Payment unknownPayment = buildPayment(502L, "PAY-UNK-FAIL", "Unknown", "120.00");

        when(billerRepository.findById(1)).thenReturn(Optional.of(biller));
        when(settlementFileRepository.existsByBillerIdAndFileName(1, "elec_unk_fail.json"))
                .thenReturn(false);
        when(paymentRepository.findByPaymentReference("PAY-UNK-FAIL"))
                .thenReturn(Optional.of(unknownPayment));
        when(unknownPaymentRetryService.resolveFromSettlement(
                502L, false, "SETTLEMENT_FAILED", "SETTLEMENT_REFUSED"))
                .thenReturn(true);
        when(paymentRepository.findCompletedPaymentsForBillerBetween(eq(1), any(), any()))
                .thenReturn(List.of());
        when(paymentRepository.findUnknownReadyForReconciliationBetween(eq(1), any(), any()))
                .thenReturn(List.of());

        RunReconciliationRequest request = new RunReconciliationRequest(
                1,
                settlementDate,
                "elec_unk_fail.json",
                List.of(new SettlementRecordItemRequest("PAY-UNK-FAIL", new BigDecimal("120.00"), "FAILED"))
        );

        ReconciliationReportResponse report = reconciliationService.runReconciliation(request, null);

        assertEquals("MATCHED", report.status());
        assertEquals(1, report.matchedCount());
        assertEquals(0, report.differenceCount());
        verify(unknownPaymentRetryService).resolveFromSettlement(
                502L, false, "SETTLEMENT_FAILED", "SETTLEMENT_REFUSED"
        );
    }

    @Test
    void runReconciliation_unknownWithAmountMismatch_doesNotAutoResolve() {
        Payment unknownPayment = buildPayment(503L, "PAY-UNK-AMT", "Unknown", "100.00");

        when(billerRepository.findById(1)).thenReturn(Optional.of(biller));
        when(settlementFileRepository.existsByBillerIdAndFileName(1, "elec_unk_amt.json"))
                .thenReturn(false);
        when(paymentRepository.findByPaymentReference("PAY-UNK-AMT"))
                .thenReturn(Optional.of(unknownPayment));
        when(paymentRepository.findCompletedPaymentsForBillerBetween(eq(1), any(), any()))
                .thenReturn(List.of());
        when(paymentRepository.findUnknownReadyForReconciliationBetween(eq(1), any(), any()))
                .thenReturn(List.of());

        RunReconciliationRequest request = new RunReconciliationRequest(
                1,
                settlementDate,
                "elec_unk_amt.json",
                List.of(new SettlementRecordItemRequest("PAY-UNK-AMT", new BigDecimal("90.00"), "COMPLETED"))
        );

        ReconciliationReportResponse report = reconciliationService.runReconciliation(request, 99L);

        assertEquals("DISCREPANCIES_FOUND", report.status());
        assertEquals(2, report.differenceCount());
        verify(unknownPaymentRetryService, never()).resolveFromSettlement(any(), anyBoolean(), any(), any());
    }

    @Test
    void runReconciliation_unknownMissingFromSettlement_resolvesAndFlagsDiscrepancy() {
        Payment unknownPayment = buildPayment(504L, "PAY-UNK-MISS", "Unknown", "80.00");

        when(billerRepository.findById(1)).thenReturn(Optional.of(biller));
        when(settlementFileRepository.existsByBillerIdAndFileName(1, "elec_unk_miss.json"))
                .thenReturn(false);
        when(paymentRepository.findCompletedPaymentsForBillerBetween(eq(1), any(), any()))
                .thenReturn(List.of());
        when(paymentRepository.findUnknownReadyForReconciliationBetween(eq(1), any(), any()))
                .thenReturn(List.of(unknownPayment));
        when(unknownPaymentRetryService.resolveFromSettlement(
                504L, false, "MISSING_IN_SETTLEMENT", "SETTLEMENT_MISSING"))
                .thenReturn(true);

        RunReconciliationRequest request = new RunReconciliationRequest(
                1,
                settlementDate,
                "elec_unk_miss.json",
                List.of()
        );

        ReconciliationReportResponse report = reconciliationService.runReconciliation(request, null);

        assertEquals("DISCREPANCIES_FOUND", report.status());
        assertEquals(1, report.differenceCount());
        assertEquals(ReconciliationDifference.TYPE_MISSING_IN_SETTLEMENT,
                report.discrepancies().get(0).differenceType());
        assertTrue(report.discrepancies().get(0).detail().contains("marked Failed and refunded"));
    }

    @Test
    void runReconciliation_paidSettlementAndRefundedPaylink_matchWithoutStatusMismatch() {
        Payment completedPayment = buildPayment(601L, "PAY-PAID-01", "Completed", "145.50");
        Payment refundedPayment = buildPayment(602L, "PAY-REF-02", "Refunded", "90.00");

        when(billerRepository.findById(1)).thenReturn(Optional.of(biller));
        when(settlementFileRepository.existsByBillerIdAndFileName(1, "aqua_paid_refunded.csv"))
                .thenReturn(false);
        when(paymentRepository.findByPaymentReference("PAY-PAID-01"))
                .thenReturn(Optional.of(completedPayment));
        when(paymentRepository.findByPaymentReference("PAY-REF-02"))
                .thenReturn(Optional.of(refundedPayment));
        when(paymentRepository.findCompletedPaymentsForBillerBetween(eq(1), any(), any()))
                .thenReturn(List.of(completedPayment));
        when(paymentRepository.findUnknownReadyForReconciliationBetween(eq(1), any(), any()))
                .thenReturn(List.of());

        RunReconciliationRequest request = new RunReconciliationRequest(
                1,
                settlementDate,
                "aqua_paid_refunded.csv",
                List.of(
                        new SettlementRecordItemRequest("PAY-PAID-01", new BigDecimal("145.50"), "PAID"),
                        new SettlementRecordItemRequest("PAY-REF-02", new BigDecimal("90.00"), "FAILED")
                )
        );

        ReconciliationReportResponse report = reconciliationService.runReconciliation(request, 99L);

        assertEquals("MATCHED", report.status());
        assertEquals(2, report.matchedCount());
        assertEquals(0, report.differenceCount());
    }
}