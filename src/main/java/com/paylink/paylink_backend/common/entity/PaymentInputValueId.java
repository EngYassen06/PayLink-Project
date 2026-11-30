package com.paylink.paylink_backend.common.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.validation.constraints.NotNull;
import org.hibernate.Hibernate;

import java.io.Serializable;
import java.util.Objects;

@Embeddable
public class PaymentInputValueId implements Serializable {
    private static final long serialVersionUID = 7618720443914219411L;
    @NotNull
    @Column(name = "payment_id", nullable = false)
    private Long paymentId;

    @NotNull
    @Column(name = "field_id", nullable = false)
    private Integer fieldId;

    public Long getPaymentId() {
        return paymentId;
    }

    public void setPaymentId(Long paymentId) {
        this.paymentId = paymentId;
    }

    public Integer getFieldId() {
        return fieldId;
    }

    public void setFieldId(Integer fieldId) {
        this.fieldId = fieldId;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (o == null || Hibernate.getClass(this) != Hibernate.getClass(o)) {
            return false;
        }
        PaymentInputValueId entity = (PaymentInputValueId) o;
        return Objects.equals(this.paymentId, entity.paymentId) &&
                Objects.equals(this.fieldId, entity.fieldId);
    }

    @Override
    public int hashCode() {
        return Objects.hash(paymentId, fieldId);
    }

}