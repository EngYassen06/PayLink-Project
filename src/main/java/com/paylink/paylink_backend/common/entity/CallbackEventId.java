package com.paylink.paylink_backend.common.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.hibernate.Hibernate;

import java.io.Serializable;
import java.util.Objects;

@Embeddable
public class CallbackEventId implements Serializable {
    private static final long serialVersionUID = -9088991881946393540L;
    @NotNull
    @Column(name = "biller_id", nullable = false)
    private Integer billerId;

    @Size(max = 200)
    @NotNull
    @Column(name = "event_key", nullable = false, length = 200)
    private String eventKey;

    public Integer getBillerId() {
        return billerId;
    }

    public void setBillerId(Integer billerId) {
        this.billerId = billerId;
    }

    public String getEventKey() {
        return eventKey;
    }

    public void setEventKey(String eventKey) {
        this.eventKey = eventKey;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (o == null || Hibernate.getClass(this) != Hibernate.getClass(o)) {
            return false;
        }
        CallbackEventId entity = (CallbackEventId) o;
        return Objects.equals(this.billerId, entity.billerId) &&
                Objects.equals(this.eventKey, entity.eventKey);
    }

    @Override
    public int hashCode() {
        return Objects.hash(billerId, eventKey);
    }

}