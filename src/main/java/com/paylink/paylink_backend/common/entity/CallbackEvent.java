package com.paylink.paylink_backend.common.entity;

import jakarta.persistence.*;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.hibernate.annotations.ColumnDefault;

import java.time.Instant;

@Entity
@Table(name = "callback_event")
public class CallbackEvent {
    @EmbeddedId
    private CallbackEventId id;

    @MapsId("billerId")
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "biller_id", nullable = false)
    private Biller biller;

    @Size(max = 20)
    @NotNull
    @Column(name = "key_source", nullable = false, length = 20)
    private String keySource;

    @NotNull
    @ColumnDefault("(utc_timestamp(3))")
    @Column(name = "first_received_at", nullable = false)
    private Instant firstReceivedAt;

    public CallbackEventId getId() {
        return id;
    }

    public void setId(CallbackEventId id) {
        this.id = id;
    }

    public Biller getBiller() {
        return biller;
    }

    public void setBiller(Biller biller) {
        this.biller = biller;
    }

    public String getKeySource() {
        return keySource;
    }

    public void setKeySource(String keySource) {
        this.keySource = keySource;
    }

    public Instant getFirstReceivedAt() {
        return firstReceivedAt;
    }

    public void setFirstReceivedAt(Instant firstReceivedAt) {
        this.firstReceivedAt = firstReceivedAt;
    }

}