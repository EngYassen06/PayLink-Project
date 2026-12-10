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
@Table(name = "service_input_field")
public class ServiceInputField {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "field_id", nullable = false)
    private Integer id;

    @NotNull
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "service_id", nullable = false)
    private BillerService service;

    @Size(max = 50)
    @NotNull
    @Column(name = "field_key", nullable = false, length = 50)
    private String fieldKey;

    @Size(max = 100)
    @NotNull
    @Column(name = "label", nullable = false, length = 100)
    private String label;

    @Size(max = 20)
    @NotNull
    @Column(name = "data_type", nullable = false, length = 20)
    private String dataType;

    @NotNull
    @Column(name = "is_required", nullable = false)
    private Boolean isRequired = false;

    @Size(max = 255)
    @Column(name = "validation_pattern")
    private String validationPattern;

    @NotNull
    @Column(name = "display_order", nullable = false)
    private Integer displayOrder;

    @NotNull
    @Column(name = "is_active", nullable = false)
    private Boolean isActive = false;

    @NotNull
    @ColumnDefault("(utc_timestamp(3))")
    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

}