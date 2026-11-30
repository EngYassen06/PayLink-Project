package com.paylink.paylink_backend.biller.dtos;


import lombok.Data;

@Data
public class BillerDto {
    private Integer id;
    private String code;
    private String name;
    private Boolean isActive;
    private String integrationType;
    private Integer timeoutSeconds;
    private Integer callbackWaitSeconds;
}
