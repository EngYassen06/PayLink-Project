package com.paylink.mocks.aquaco.soap;

import com.fasterxml.jackson.dataformat.xml.annotation.JacksonXmlProperty;
import com.paylink.mocks.aquaco.config.SimulationConfig.FailureMode;
import java.math.BigDecimal;

public class SoapRequestBody {

    @JacksonXmlProperty(localName = "GetWaterBillRequest")
    private GetWaterBillRequest getWaterBillRequest;

    @JacksonXmlProperty(localName = "PayWaterBillRequest")
    private PayWaterBillRequest payWaterBillRequest;

    @JacksonXmlProperty(localName = "GetPaymentStatusRequest")
    private GetPaymentStatusRequest getPaymentStatusRequest;

    @JacksonXmlProperty(localName = "GetSettlementRequest")
    private GetSettlementRequest getSettlementRequest;

    @JacksonXmlProperty(localName = "UpdateAdminConfigRequest")
    private UpdateAdminConfigRequest updateAdminConfigRequest;

    @JacksonXmlProperty(localName = "HealthCheckRequest")
    private HealthCheckRequest healthCheckRequest;

    public GetWaterBillRequest getGetWaterBillRequest() { return getWaterBillRequest; }
    public void setGetWaterBillRequest(GetWaterBillRequest r) { this.getWaterBillRequest = r; }

    public PayWaterBillRequest getPayWaterBillRequest() { return payWaterBillRequest; }
    public void setPayWaterBillRequest(PayWaterBillRequest r) { this.payWaterBillRequest = r; }

    public GetPaymentStatusRequest getGetPaymentStatusRequest() { return getPaymentStatusRequest; }
    public void setGetPaymentStatusRequest(GetPaymentStatusRequest r) { this.getPaymentStatusRequest = r; }

    public GetSettlementRequest getGetSettlementRequest() { return getSettlementRequest; }
    public void setGetSettlementRequest(GetSettlementRequest r) { this.getSettlementRequest = r; }

    public UpdateAdminConfigRequest getUpdateAdminConfigRequest() { return updateAdminConfigRequest; }
    public void setUpdateAdminConfigRequest(UpdateAdminConfigRequest r) { this.updateAdminConfigRequest = r; }

    public HealthCheckRequest getHealthCheckRequest() { return healthCheckRequest; }
    public void setHealthCheckRequest(HealthCheckRequest r) { this.healthCheckRequest = r; }

    public static class GetWaterBillRequest {
        private String accountNumber;
        public String getAccountNumber() { return accountNumber; }
        public void setAccountNumber(String accountNumber) { this.accountNumber = accountNumber; }
    }

    public static class PayWaterBillRequest {
        private String billId;
        private String paymentRef;
        private BigDecimal amount;

        public String getBillId() { return billId; }
        public void setBillId(String billId) { this.billId = billId; }
        public String getPaymentRef() { return paymentRef; }
        public void setPaymentRef(String paymentRef) { this.paymentRef = paymentRef; }
        public BigDecimal getAmount() { return amount; }
        public void setAmount(BigDecimal amount) { this.amount = amount; }
    }

    public static class GetPaymentStatusRequest {
        private String paymentRef;
        public String getPaymentRef() { return paymentRef; }
        public void setPaymentRef(String paymentRef) { this.paymentRef = paymentRef; }
    }

    public static class GetSettlementRequest {}

    public static class UpdateAdminConfigRequest {
        private Long delayMs;
        private FailureMode failureMode;

        public Long getDelayMs() { return delayMs; }
        public void setDelayMs(Long delayMs) { this.delayMs = delayMs; }
        public FailureMode getFailureMode() { return failureMode; }
        public void setFailureMode(FailureMode failureMode) { this.failureMode = failureMode; }
    }

    public static class HealthCheckRequest {}
}