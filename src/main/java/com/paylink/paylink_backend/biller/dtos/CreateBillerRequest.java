package com.paylink.paylink_backend.biller.dtos;

import jakarta.validation.constraints.*;
import lombok.Data;

@Data
public class CreateBillerRequest {

    @NotBlank(message = "Biller name is required")
    @Size(max = 100, message = "Biller name must not exceed 100 characters")
    private String name;

    @NotBlank(message = "Biller code is required")
    @Size(max = 30, message = "Biller code must not exceed 30 characters")
    private String code;

    @NotBlank(message = "Integration type is required")
    @Pattern(
            regexp = "^(REST_JSON|SOAP_XML|ASYNC_REST|BATCH_CSV)$",
            message = "Integration type must be one of: REST_JSON, SOAP_XML, ASYNC_REST, BATCH_CSV"
    )
    private String integrationType;

    @Positive(message = "Timeout seconds must be greater than 0")
    private Integer timeoutSeconds;

    @Positive(message = "Callback wait seconds must be greater than 0")
    private Integer callbackWaitSeconds;
}