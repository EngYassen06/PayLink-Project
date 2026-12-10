package com.paylink.mocks.toupnet.dtos;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import java.math.BigDecimal;

public record TopUpRequest(

        @NotBlank(message = "paymentRef is required")
        String paymentRef,

        @NotBlank(message = "phoneNumber is required")
        @Pattern(regexp = "^01[0125][0-9]{8}$", message = "Invalid Egyptian mobile number format")
        String phoneNumber,

        @NotNull(message = "amount is required")
        @DecimalMin(value = "5.00", message = "Minimum top-up amount is 5.00 EGP")
        @DecimalMax(value = "1000.00", message = "Maximum top-up amount is 1000.00 EGP")
        BigDecimal amount,

        @NotBlank(message = "callbackUrl is required")
        @Pattern(regexp = "^https?://.+", message = "callbackUrl must be a valid HTTP/HTTPS URL")
        String callbackUrl
) {}