package com.paylink.paylink_backend.biller.dtos;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

public record CreateBillerRequest(
        @NotBlank(message = "Biller name is required")
        @Size(max = 100, message = "Biller name must not exceed 100 characters")
        String name,

        @NotBlank(message = "Biller code is required")
        @Size(max = 30, message = "Biller code must not exceed 30 characters")
        String code,

        @NotBlank(message = "Integration type is required")
        @Pattern(
                regexp = "^(REST_JSON|SOAP_XML|ASYNC_REST|BATCH_CSV)$",
                message = "Integration type must be one of: REST_JSON, SOAP_XML, ASYNC_REST, BATCH_CSV"
        )
        String integrationType,

        @Positive(message = "Timeout seconds must be greater than 0")
        Integer timeoutSeconds,

        @Positive(message = "Callback wait seconds must be greater than 0")
        Integer callbackWaitSeconds,

        @Size(max = 500, message = "Reason cannot exceed 500 characters")
        String reason
) {
    public CreateBillerRequest(
            String name,
            String code,
            String integrationType,
            Integer timeoutSeconds,
            Integer callbackWaitSeconds) {
        this(name, code, integrationType, timeoutSeconds, callbackWaitSeconds, null);
    }
}