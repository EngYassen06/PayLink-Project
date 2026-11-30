package com.paylink.paylink_backend.common.entity;

import jakarta.persistence.*;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.hibernate.annotations.ColumnDefault;

import java.time.Instant;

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

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public CallbackEvent getCallbackEvent() {
        return callbackEvent;
    }

    public void setCallbackEvent(CallbackEvent callbackEvent) {
        this.callbackEvent = callbackEvent;
    }

    public Payment getPayment() {
        return payment;
    }

    public void setPayment(Payment payment) {
        this.payment = payment;
    }

    public String getKind() {
        return kind;
    }

    public void setKind(String kind) {
        this.kind = kind;
    }

    public String getOutcome() {
        return outcome;
    }

    public void setOutcome(String outcome) {
        this.outcome = outcome;
    }

    public String getBillerErrorCode() {
        return billerErrorCode;
    }

    public void setBillerErrorCode(String billerErrorCode) {
        this.billerErrorCode = billerErrorCode;
    }

    public String getExternalEventId() {
        return externalEventId;
    }

    public void setExternalEventId(String externalEventId) {
        this.externalEventId = externalEventId;
    }

    public String getRawPayload() {
        return rawPayload;
    }

    public void setRawPayload(String rawPayload) {
        this.rawPayload = rawPayload;
    }

    public Instant getOccurredAt() {
        return occurredAt;
    }

    public void setOccurredAt(Instant occurredAt) {
        this.occurredAt = occurredAt;
    }

}