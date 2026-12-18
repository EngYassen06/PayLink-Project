package com.paylink.paylink_backend.reconciliation.service;

import com.paylink.paylink_backend.audit.AuditService;
import com.paylink.paylink_backend.common.entity.Biller;
import com.paylink.paylink_backend.common.entity.Payment;
import com.paylink.paylink_backend.common.entity.ReconciliationDifference;
import com.paylink.paylink_backend.common.entity.SettlementFile;
import com.paylink.paylink_backend.common.entity.SettlementRecord;
import com.paylink.paylink_backend.common.exception.DuplicateResourceException;
import com.paylink.paylink_backend.common.exception.ResourceNotFoundException;
import com.paylink.paylink_backend.common.repository.BillerRepository;
import com.paylink.paylink_backend.common.repository.ReconciliationDifferenceRepository;
import com.paylink.paylink_backend.common.repository.SettlementFileRepository;
import com.paylink.paylink_backend.common.repository.SettlementRecordRepository;
import com.paylink.paylink_backend.payment.service.UnknownPaymentRetryService;
import com.paylink.paylink_backend.reconciliation.dtos.ReconciliationDifferenceDto;
import com.paylink.paylink_backend.reconciliation.dtos.ReconciliationReportResponse;
import com.paylink.paylink_backend.reconciliation.dtos.RunReconciliationRequest;
import com.paylink.paylink_backend.reconciliation.dtos.SettlementRecordItemRequest;
import com.paylink.paylink_backend.reconciliation.repository.ReconciliationPaymentRepository;
import lombok.AllArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

@Service
@AllArgsConstructor
public class ReconciliationService {

    private final BillerRepository billerRepository;
    private final SettlementFileRepository settlementFileRepository;
    private final SettlementRecordRepository settlementRecordRepository;
    private final ReconciliationDifferenceRepository differenceRepository;
    private final ReconciliationPaymentRepository paymentRepository;
    private final AuditService auditService;
    private final UnknownPaymentRetryService unknownPaymentRetryService;

    @Transactional
    public ReconciliationReportResponse runReconciliation(RunReconciliationRequest request, Long actorUserId) {
        String normalizedFileName = request.fileName().trim();

        Biller biller = billerRepository.findById(request.billerId())
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Biller not found with id: " + request.billerId()
                ));

        if (settlementFileRepository.existsByBillerIdAndFileName(biller.getId(), normalizedFileName)) {
            throw new DuplicateResourceException(
                    "Settlement file '" + normalizedFileName + "' already exists for biller " + biller.getCode()
            );
        }

        Instant now = Instant.now();
        SettlementFile file = new SettlementFile();
        file.setBiller(biller);
        file.setSettlementDate(request.settlementDate());
        file.setFileName(normalizedFileName);
        file.setReceivedAt(now);
        file.setStatus("PROCESSING");

        SettlementFile savedFile;
        try {
            savedFile = settlementFileRepository.saveAndFlush(file);
        } catch (DataIntegrityViolationException ex) {
            throw new DuplicateResourceException(
                    "Settlement file '" + normalizedFileName + "' already exists for biller " + biller.getCode()
            );
        }

        List<ReconciliationDifference> differences = new ArrayList<>();
        Set<String> seenReferencesInFile = new HashSet<>();
        int matchedCount = 0;

        for (SettlementRecordItemRequest item : request.records()) {
            String ref = item.paymentReference().trim();
            Optional<Payment> paymentOpt = paymentRepository.findByPaymentReference(ref);

            SettlementRecord record = new SettlementRecord();
            record.setSettlementFile(savedFile);
            record.setPayment(paymentOpt.orElse(null));
            record.setPaymentReference(paymentOpt.map(Payment::getPaymentReference).orElse(ref));
            record.setReportedAmount(item.reportedAmount());
            record.setReportedStatus(item.reportedStatus().trim());
            record.setCreatedAt(now);

            SettlementRecord savedRecord = settlementRecordRepository.save(record);

            if (paymentOpt.isEmpty()) {
                differences.add(differenceRepository.save(buildDifference(
                        savedFile,
                        savedRecord,
                        null,
                        ReconciliationDifference.TYPE_MISSING_IN_PAYLINK,
                        "Settlement record " + ref + " not found in PayLink payments",
                        now
                )));
                continue;
            }

            Payment payment = paymentOpt.get();
            boolean isDuplicateLineInFile = !seenReferencesInFile.add(payment.getPaymentReference());
            boolean hasDiscrepancy = false;
            boolean amountMatches = item.reportedAmount().compareTo(payment.getBillAmount()) == 0;

            if (isDuplicateLineInFile) {
                hasDiscrepancy = true;
                differences.add(differenceRepository.save(buildDifference(
                        savedFile,
                        savedRecord,
                        payment,
                        ReconciliationDifference.TYPE_DUPLICATE_ENTRY,
                        "Duplicate settlement entry for payment " + payment.getPaymentReference(),
                        now
                )));
            }

            if (!amountMatches) {
                hasDiscrepancy = true;
                differences.add(differenceRepository.save(buildDifference(
                        savedFile,
                        savedRecord,
                        payment,
                        ReconciliationDifference.TYPE_AMOUNT_MISMATCH,
                        "Amount mismatch for " + payment.getPaymentReference()
                                + ": PayLink=" + payment.getBillAmount()
                                + ", Settlement=" + item.reportedAmount(),
                        now
                )));
            }

            boolean resolvedUnknown = false;
            if (!isDuplicateLineInFile && amountMatches && "Unknown".equalsIgnoreCase(payment.getStatus())) {
                if (isSettlementSuccess(item.reportedStatus())) {
                    resolvedUnknown = unknownPaymentRetryService.resolveFromSettlement(
                            payment.getId(), true, null, "SETTLEMENT_CONFIRMED"
                    );
                } else if (isSettlementFailure(item.reportedStatus())) {
                    resolvedUnknown = unknownPaymentRetryService.resolveFromSettlement(
                            payment.getId(), false, "SETTLEMENT_FAILED", "SETTLEMENT_REFUSED"
                    );
                }
            }

            if (!resolvedUnknown && !isStatusCompatible(payment.getStatus(), item.reportedStatus())) {
                hasDiscrepancy = true;
                differences.add(differenceRepository.save(buildDifference(
                        savedFile,
                        savedRecord,
                        payment,
                        ReconciliationDifference.TYPE_STATUS_MISMATCH,
                        "Status mismatch for " + payment.getPaymentReference()
                                + ": PayLink=" + payment.getStatus()
                                + ", Settlement=" + item.reportedStatus().trim(),
                        now
                )));
            }

            if (!hasDiscrepancy) {
                matchedCount++;
            }
        }

        Instant startOfDay = request.settlementDate().atStartOfDay(ZoneOffset.UTC).toInstant();
        Instant endOfDay = request.settlementDate().plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant();
        List<Payment> completedInPaylink = paymentRepository.findCompletedPaymentsForBillerBetween(
                biller.getId(),
                startOfDay,
                endOfDay
        );

        for (Payment payment : completedInPaylink) {
            if (!seenReferencesInFile.contains(payment.getPaymentReference())) {
                differences.add(differenceRepository.save(buildDifference(
                        savedFile,
                        null,
                        payment,
                        ReconciliationDifference.TYPE_MISSING_IN_SETTLEMENT,
                        "Completed PayLink payment " + payment.getPaymentReference()
                                + " missing from settlement file " + normalizedFileName,
                        now
                )));
            }
        }

        List<Payment> unknownInPaylink = paymentRepository.findUnknownReadyForReconciliationBetween(
                biller.getId(),
                startOfDay,
                endOfDay
        );

        for (Payment payment : unknownInPaylink) {
            if (!seenReferencesInFile.contains(payment.getPaymentReference())) {
                boolean resolved = unknownPaymentRetryService.resolveFromSettlement(
                        payment.getId(), false, "MISSING_IN_SETTLEMENT", "SETTLEMENT_MISSING"
                );
                String detail = resolved
                        ? "Unknown PayLink payment " + payment.getPaymentReference()
                        + " missing from settlement file " + normalizedFileName
                        + "; marked Failed and refunded"
                        : "Unknown PayLink payment " + payment.getPaymentReference()
                        + " missing from settlement file " + normalizedFileName
                        + "; status changed concurrently before update";
                differences.add(differenceRepository.save(buildDifference(
                        savedFile,
                        null,
                        payment,
                        ReconciliationDifference.TYPE_MISSING_IN_SETTLEMENT,
                        detail,
                        now
                )));
            }
        }

        savedFile.setStatus(differences.isEmpty() ? "MATCHED" : "DISCREPANCIES_FOUND");
        settlementFileRepository.save(savedFile);

        auditService.log(
                actorUserId,
                "RUN_RECONCILIATION",
                "SETTLEMENT_FILE",
                savedFile.getId().toString(),
                "Reconciled file '" + normalizedFileName + "' for biller " + biller.getCode()
                        + " (" + savedFile.getStatus() + ", discrepancies=" + differences.size() + ")"
        );

        List<ReconciliationDifferenceDto> differenceDtos = differences.stream()
                .map(ReconciliationDifferenceDto::from)
                .toList();

        return new ReconciliationReportResponse(
                savedFile.getId(),
                biller.getId(),
                biller.getCode(),
                savedFile.getSettlementDate(),
                savedFile.getFileName(),
                savedFile.getStatus(),
                savedFile.getReceivedAt(),
                request.records().size(),
                matchedCount,
                differenceDtos.size(),
                differenceDtos
        );
    }

    @Transactional(readOnly = true)
    public List<ReconciliationReportResponse> getReports(Integer billerId, LocalDate settlementDate) {
        List<SettlementFile> files = settlementFileRepository.findReportsByFilter(billerId, settlementDate);
        List<ReconciliationReportResponse> reports = new ArrayList<>();

        for (SettlementFile file : files) {
            List<SettlementRecord> records = settlementRecordRepository.findBySettlementFileId(file.getId());
            List<ReconciliationDifference> differences =
                    differenceRepository.findBySettlementFileIdOrderByIdAsc(file.getId());

            Set<Long> discrepantRecordIds = new HashSet<>();
            for (ReconciliationDifference diff : differences) {
                if (diff.getSettlementRecord() != null && diff.getSettlementRecord().getId() != null) {
                    discrepantRecordIds.add(diff.getSettlementRecord().getId());
                }
            }

            int matchedCount = Math.max(0, records.size() - discrepantRecordIds.size());
            List<ReconciliationDifferenceDto> differenceDtos = differences.stream()
                    .map(ReconciliationDifferenceDto::from)
                    .toList();

            reports.add(new ReconciliationReportResponse(
                    file.getId(),
                    file.getBiller().getId(),
                    file.getBiller().getCode(),
                    file.getSettlementDate(),
                    file.getFileName(),
                    file.getStatus(),
                    file.getReceivedAt(),
                    records.size(),
                    matchedCount,
                    differenceDtos.size(),
                    differenceDtos
            ));
        }

        return reports;
    }

    private boolean isSettlementSuccess(String reportedStatus) {
        String normalizedReported = reportedStatus.trim().toUpperCase();
        return "COMPLETED".equals(normalizedReported)
                || "SUCCESS".equals(normalizedReported)
                || "SETTLED".equals(normalizedReported)
                || "PAID".equals(normalizedReported);
    }

    private boolean isSettlementFailure(String reportedStatus) {
        String normalizedReported = reportedStatus.trim().toUpperCase();
        return "FAILED".equals(normalizedReported)
                || "FAILURE".equals(normalizedReported)
                || "REJECTED".equals(normalizedReported);
    }

    private boolean isStatusCompatible(String paylinkStatus, String reportedStatus) {
        boolean settlementReportsSuccess = isSettlementSuccess(reportedStatus);
        boolean settlementReportsFailure = isSettlementFailure(reportedStatus);

        if ("Completed".equalsIgnoreCase(paylinkStatus)) {
            return settlementReportsSuccess;
        }
        if (settlementReportsSuccess) {
            return false;
        }
        if ("Failed".equalsIgnoreCase(paylinkStatus)
                || "Rejected".equalsIgnoreCase(paylinkStatus)
                || "Refunded".equalsIgnoreCase(paylinkStatus)) {
            return settlementReportsFailure;
        }
        return false;
    }

    private ReconciliationDifference buildDifference(
            SettlementFile file,
            SettlementRecord record,
            Payment payment,
            String type,
            String detail,
            Instant createdAt
    ) {
        ReconciliationDifference diff = new ReconciliationDifference();
        diff.setSettlementFile(file);
        diff.setSettlementRecord(record);
        diff.setPayment(payment);
        diff.setDifferenceType(type);
        diff.setDetail(detail);
        diff.setReviewStatus(ReconciliationDifference.REVIEW_OPEN);
        diff.setCreatedAt(createdAt);
        return diff;
    }
}