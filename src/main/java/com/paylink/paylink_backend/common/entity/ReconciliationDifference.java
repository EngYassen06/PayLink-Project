package com.paylink.paylink_backend.common.entity;

import jakarta.persistence.*;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.hibernate.annotations.ColumnDefault;

import java.time.Instant;

@Entity
@Table(name = "reconciliation_difference")
public class ReconciliationDifference {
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
    @ColumnDefault("(_utf8mb4'OPEN')")
    @Column(name = "review_status", nullable = false, length = 10)
    private String reviewStatus;

    @Size(max = 1000)
    @Column(name = "review_note", length = 1000)
    private String reviewNote;

    @Column(name = "reviewed_at")
    private Instant reviewedAt;

    @NotNull
    @ColumnDefault("(utc_timestamp(3))")
    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public SettlementFile getSettlementFile() {
        return settlementFile;
    }

    public void setSettlementFile(SettlementFile settlementFile) {
        this.settlementFile = settlementFile;
    }

    public SettlementRecord getSettlementRecord() {
        return settlementRecord;
    }

    public void setSettlementRecord(SettlementRecord settlementRecord) {
        this.settlementRecord = settlementRecord;
    }

    public Payment getPayment() {
        return payment;
    }

    public void setPayment(Payment payment) {
        this.payment = payment;
    }

    public User getReviewedBy() {
        return reviewedBy;
    }

    public void setReviewedBy(User reviewedBy) {
        this.reviewedBy = reviewedBy;
    }

    public String getDifferenceType() {
        return differenceType;
    }

    public void setDifferenceType(String differenceType) {
        this.differenceType = differenceType;
    }

    public String getDetail() {
        return detail;
    }

    public void setDetail(String detail) {
        this.detail = detail;
    }

    public String getReviewStatus() {
        return reviewStatus;
    }

    public void setReviewStatus(String reviewStatus) {
        this.reviewStatus = reviewStatus;
    }

    public String getReviewNote() {
        return reviewNote;
    }

    public void setReviewNote(String reviewNote) {
        this.reviewNote = reviewNote;
    }

    public Instant getReviewedAt() {
        return reviewedAt;
    }

    public void setReviewedAt(Instant reviewedAt) {
        this.reviewedAt = reviewedAt;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(Instant createdAt) {
        this.createdAt = createdAt;
    }

}