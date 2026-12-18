package com.paylink.paylink_backend.common.entity;

import jakarta.persistence.Column;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.MapsId;
import jakarta.persistence.Table;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.ColumnDefault;

import java.time.Instant;

@Getter
@Setter
@Entity
@Table(name = "callback_event")
public class CallbackEvent {

    @EmbeddedId
    private CallbackEventId id;

    @MapsId("billerId")
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "biller_id", nullable = false)
    private Biller biller;

    @NotNull
    @Size(max = 20)
    @Column(name = "key_source", nullable = false, length = 20)
    private String keySource;

    @NotNull
    @ColumnDefault("(utc_timestamp(3))")
    @Column(name = "first_received_at", nullable = false)
    private Instant firstReceivedAt;
}