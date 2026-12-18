package com.paylink.mocks.aquaco.soap;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.dataformat.xml.annotation.JacksonXmlElementWrapper;
import com.fasterxml.jackson.dataformat.xml.annotation.JacksonXmlProperty;
import java.math.BigDecimal;
import java.util.List;

@JsonInclude(JsonInclude.Include.NON_NULL)
public class SoapResponseBody {

    @JacksonXmlProperty(localName = "GetWaterBillResponse")
    private GetWaterBillResponse getWaterBillResponse;

    @JacksonXmlProperty(localName = "PayWaterBillResponse")
    private PayWaterBillResponse payWaterBillResponse;

    @JacksonXmlProperty(localName = "GetPaymentStatusResponse")
    private GetPaymentStatusResponse getPaymentStatusResponse;

    @JacksonXmlProperty(localName = "GetSettlementResponse")
    private GetSettlementResponse getSettlementResponse;

    @JacksonXmlProperty(localName = "UpdateAdminConfigResponse")
    private UpdateAdminConfigResponse updateAdminConfigResponse;

    @JacksonXmlProperty(localName = "HealthCheckResponse")
    private HealthCheckResponse healthCheckResponse;

    @JacksonXmlProperty(localName = "Fault", namespace = "http://schemas.xmlsoap.org/soap/envelope/")
    private SoapFault fault;

    public static SoapResponseBody ofBill(GetWaterBillResponse r) {
        SoapResponseBody b = new SoapResponseBody();
        b.getWaterBillResponse = r;
        return b;
    }

    public static SoapResponseBody ofPayment(PayWaterBillResponse r) {
        SoapResponseBody b = new SoapResponseBody();
        b.payWaterBillResponse = r;
        return b;
    }

    public static SoapResponseBody ofPaymentStatus(GetPaymentStatusResponse r) {
        SoapResponseBody b = new SoapResponseBody();
        b.getPaymentStatusResponse = r;
        return b;
    }

    public static SoapResponseBody ofSettlement(GetSettlementResponse r) {
        SoapResponseBody b = new SoapResponseBody();
        b.getSettlementResponse = r;
        return b;
    }

    public static SoapResponseBody ofConfig(UpdateAdminConfigResponse r) {
        SoapResponseBody b = new SoapResponseBody();
        b.updateAdminConfigResponse = r;
        return b;
    }

    public static SoapResponseBody ofHealth(HealthCheckResponse r) {
        SoapResponseBody b = new SoapResponseBody();
        b.healthCheckResponse = r;
        return b;
    }

    public static SoapResponseBody ofFault(String code, String message) {
        SoapResponseBody b = new SoapResponseBody();
        b.fault = new SoapFault(code, message);
        return b;
    }

    public GetWaterBillResponse getGetWaterBillResponse() { return getWaterBillResponse; }
    public PayWaterBillResponse getPayWaterBillResponse() { return payWaterBillResponse; }
    public GetPaymentStatusResponse getGetPaymentStatusResponse() { return getPaymentStatusResponse; }
    public GetSettlementResponse getGetSettlementResponse() { return getSettlementResponse; }
    public UpdateAdminConfigResponse getUpdateAdminConfigResponse() { return updateAdminConfigResponse; }
    public HealthCheckResponse getHealthCheckResponse() { return healthCheckResponse; }
    public SoapFault getFault() { return fault; }

    public record GetWaterBillResponse(
            String billId,
            String accountNumber,
            String subscriberName,
            String address,
            double consumptionCubicMeters,
            BigDecimal amount,
            String currency,
            String billingPeriod,
            String dueDate,
            String status,
            String paymentRef
    ) {}

    public record PayWaterBillResponse(
            String billId,
            String accountNumber,
            String paymentRef,
            BigDecimal amount,
            String currency,
            String status,
            String paidAt,
            String message
    ) {}

    public record GetPaymentStatusResponse(
            String paymentRef,
            String billId,
            String status,
            BigDecimal amount,
            String currency,
            String paidAt
    ) {}

    public record GetSettlementResponse(
            String currency,
            int totalPaidBills,
            BigDecimal totalCollectedAmount,
            @JacksonXmlElementWrapper(localName = "transactions")
            @JacksonXmlProperty(localName = "transaction")
            List<PayWaterBillResponse> transactions
    ) {}

    public record UpdateAdminConfigResponse(
            String delayMs,
            String failureMode,
            String message
    ) {}

    public record HealthCheckResponse(
            String status,
            String service,
            String timestamp
    ) {}

    public record SoapFault(
            @JacksonXmlProperty(localName = "faultcode") String faultCode,
            @JacksonXmlProperty(localName = "faultstring") String faultString
    ) {}
}