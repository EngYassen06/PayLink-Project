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
@Table(name = "outbox_event")
public class OutboxEvent {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "outbox_id", nullable = false)
    private Long id;

    @NotNull
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "payment_id", nullable = false)
    private Payment payment;

    @Size(max = 25)
    @NotNull
    @Column(name = "event_type", nullable = false, length = 25)
    private String eventType;

    @Size(max = 10)
    @NotNull
    @ColumnDefault("(_utf8mb4'PENDING')")
    @Column(name = "status", nullable = false, length = 10)
    private String status;

    @Column(name = "published_at")
    private Instant publishedAt;

    @Column(name = "payload", nullable = false, columnDefinition = "MEDIUMTEXT")
    private String payload;

    @NotNull
    @ColumnDefault("(utc_timestamp(3))")
    @Column(name = "created_at", nullable = false)
    private Instant createdAt;


}