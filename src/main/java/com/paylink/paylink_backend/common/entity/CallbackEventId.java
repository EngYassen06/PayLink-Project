package com.paylink.paylink_backend.common.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.io.Serializable;
import java.util.Objects;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Embeddable
public class CallbackEventId implements Serializable {

    private static final long serialVersionUID = 1L;

    @Column(name = "biller_id", nullable = false)
    private Integer billerId;

    @Column(name = "event_key", nullable = false, length = 200)
    private String eventKey;

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof CallbackEventId that)) {
            return false;
        }
        return Objects.equals(billerId, that.billerId)
                && Objects.equals(eventKey, that.eventKey);
    }

    @Override
    public int hashCode() {
        return Objects.hash(billerId, eventKey);
    }
}