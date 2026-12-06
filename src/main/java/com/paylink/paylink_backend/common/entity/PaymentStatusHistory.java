package com.paylink.paylink_backend.common.entity;

import jakarta.persistence.*;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.ColumnDefault;

import java.time.Instant;

@Getter
@Setter
@Entity
@Table(name = "payment_status_history")
public class PaymentStatusHistory {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "history_id", nullable = false)
    private Long id;

    @NotNull
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "payment_id", nullable = false)
    private Payment payment;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "changed_by")
    private User changedBy;

    @Size(max = 12)
    @Column(name = "from_status", length = 12)
    private String fromStatus;

    @Size(max = 12)
    @NotNull
    @Column(name = "to_status", nullable = false, length = 12)
    private String toStatus;

    @Size(max = 40)
    @NotNull
    @Column(name = "`trigger`", nullable = false, length = 40)
    private String trigger;

    @NotNull
    @ColumnDefault("(utc_timestamp(3))")
    @Column(name = "changed_at", nullable = false)
    private Instant changedAt;


}