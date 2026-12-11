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

import java.math.BigDecimal;
import java.time.Instant;

@Getter
@Setter
@Entity
@Table(name = "settlement_record")
public class SettlementRecord {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "record_id", nullable = false)
    private Long id;

    @NotNull
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "settlement_file_id", nullable = false)
    private SettlementFile settlementFile;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "payment_id")
    private Payment payment;

    @Size(max = 40)
    @NotNull
    @Column(name = "payment_reference", nullable = false, length = 40)
    private String paymentReference;

    @NotNull
    @Column(name = "reported_amount", nullable = false, precision = 18, scale = 2)
    private BigDecimal reportedAmount;

    @Size(max = 30)
    @NotNull
    @Column(name = "reported_status", nullable = false, length = 30)
    private String reportedStatus;

    @NotNull
    @Column(name = "created_at", nullable = false)
    private Instant createdAt;
}