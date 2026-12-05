package com.paylink.paylink_backend.biller.dtos;

import java.util.List;

public record BillerServiceDto(
        Integer billerId,
        String billerCode,
        String billerName,
        List<ServiceDto> services
) {}
