package com.paylink.paylink_backend.common.entity;

import jakarta.persistence.*;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.ColumnDefault;

import java.time.Instant;

@Setter
@Getter
@Entity
@Table(name = "biller_interaction")
public class BillerInteraction {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "interaction_id", nullable = false)
    private Long id;

    @NotNull
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumns({
            @JoinColumn(name = "biller_id", referencedColumnName = "biller_id", nullable = false),
            @JoinColumn(name = "callback_event_key", referencedColumnName = "event_key", nullable = false)
    })
    private CallbackEvent callbackEvent;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "payment_id")
    private Payment payment;

    @Size(max = 15)
    @NotNull
    @Column(name = "kind", nullable = false, length = 15)
    private String kind;

    @Size(max = 25)
    @NotNull
    @Column(name = "outcome", nullable = false, length = 25)
    private String outcome;

    @Size(max = 50)
    @Column(name = "biller_error_code", length = 50)
    private String billerErrorCode;

    @Size(max = 200)
    @Column(name = "external_event_id", length = 200)
    private String externalEventId;

    @Column(name = "raw_payload", columnDefinition = "MEDIUMTEXT")
    private String rawPayload;

    @NotNull
    @ColumnDefault("(utc_timestamp(3))")
    @Column(name = "occurred_at", nullable = false)
    private Instant occurredAt;

}