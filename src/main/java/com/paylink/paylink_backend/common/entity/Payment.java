package com.paylink.paylink_backend.common.entity;

import jakarta.persistence.*;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.ColumnDefault;

import java.math.BigDecimal;
import java.time.Instant;

@Getter
@Setter
@Entity
@Table(name = "payment")
public class Payment {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "payment_id", nullable = false)
    private Long id;

    @NotNull
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "customer_id", nullable = false)
    private User customer;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "agent_id")
    private User agent;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "wallet_id", nullable = false)
    private Wallet wallet;

    @NotNull
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "service_id", nullable = false)
    private BillerService service;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "promotion_id")
    private Promotion promotion;

    @Size(max = 40)
    @NotNull
    @Column(name = "payment_reference", nullable = false, length = 40)
    private String paymentReference;

    @Size(max = 64)
    @NotNull
    @Column(name = "idempotency_key", nullable = false, length = 64)
    private String idempotencyKey;

    @NotNull
    @Column(name = "bill_amount", nullable = false, precision = 18, scale = 2)
    private BigDecimal billAmount;

    @NotNull
    @Column(name = "fee_amount", nullable = false, precision = 19, scale = 4)
    private BigDecimal feeAmount;

    @Size(max = 12)
    @NotNull
    @Column(name = "status", nullable = false, length = 12)
    private String status;

    @Size(max = 50)
    @Column(name = "failure_code", length = 50)
    private String failureCode;

    @Size(max = 500)
    @Column(name = "failure_message", length = 500)
    private String failureMessage;

    @Size(max = 100)
    @Column(name = "biller_reference", length = 100)
    private String billerReference;

    @Column(name = "commission_rate", precision = 9, scale = 6)
    private BigDecimal commissionRate;

    @Column(name = "commission_amount", precision = 19, scale = 4)
    private BigDecimal commissionAmount;

    @NotNull
    @ColumnDefault("(0)")
    @Column(name = "retry_count", nullable = false)
    private Integer retryCount;

    @Column(name = "next_action_at")
    private Instant nextActionAt;

    @NotNull
    @ColumnDefault("(utc_timestamp(3))")
    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @NotNull
    @ColumnDefault("(utc_timestamp(3))")
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;


}