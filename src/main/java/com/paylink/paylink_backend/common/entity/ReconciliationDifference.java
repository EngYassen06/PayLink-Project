package com.paylink.paylink_backend.common.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;

@Getter
@Setter
@Entity
@Table(name = "reconciliation_difference")
public class ReconciliationDifference {

    public static final String TYPE_STATUS_MISMATCH = "STATUS_MISMATCH";
    public static final String TYPE_AMOUNT_MISMATCH = "AMOUNT_MISMATCH";
    public static final String TYPE_MISSING_IN_SETTLEMENT = "MISSING_IN_SETTLEMENT";
    public static final String TYPE_MISSING_IN_PAYLINK = "MISSING_IN_PAYLINK";
    public static final String TYPE_DUPLICATE_ENTRY = "DUPLICATE_ENTRY";

    public static final String REVIEW_OPEN = "OPEN";
    public static final String REVIEW_RESOLVED = "RESOLVED";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "difference_id", nullable = false)
    private Long id;

    @NotNull
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "settlement_file_id", nullable = false)
    private SettlementFile settlementFile;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "settlement_record_id")
    private SettlementRecord settlementRecord;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "payment_id")
    private Payment payment;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "reviewed_by")
    private User reviewedBy;

    @Size(max = 25)
    @NotNull
    @Column(name = "difference_type", nullable = false, length = 25)
    private String differenceType;

    @Size(max = 1000)
    @NotNull
    @Column(name = "detail", nullable = false, length = 1000)
    private String detail;

    @Size(max = 10)
    @NotNull
    @Column(name = "review_status", nullable = false, length = 10)
    private String reviewStatus;

    @Size(max = 1000)
    @Column(name = "review_note", length = 1000)
    private String reviewNote;

    @Column(name = "reviewed_at")
    private Instant reviewedAt;

    @NotNull
    @Column(name = "created_at", nullable = false)
    private Instant createdAt;
}