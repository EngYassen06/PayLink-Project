package com.paylink.paylink_backend.integration;

import java.math.BigDecimal;
import java.time.Duration;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

@Component
public class ElectroCoAdapter implements BillerAdapter {

    private final String baseUrl;
    private final RestClient restClient;

    @Autowired
    public ElectroCoAdapter(
            @Value("${biller.electroco.base-url:http://electroco:9001}") String baseUrl
    ) {
        this(baseUrl, createRestClient());
    }

    public ElectroCoAdapter(String baseUrl, RestClient restClient) {
        this.baseUrl = stripTrailingSlash(baseUrl);
        this.restClient = restClient;
    }

    @Override
    public String getBillerCode() {
        return "ELECTROCO";
    }

    @Override
    public BillerInquiryResponse inquire(BillerInquiryRequest request) {
        try {
            ElectroBillResponse response = restClient.get()
                    .uri(baseUrl + "/api/v1/bills/" + request.customerReference())
                    .retrieve()
                    .body(ElectroBillResponse.class);
            if (response == null) {
                return unknownInquiry("Empty inquiry response");
            }
            return new BillerInquiryResponse(
                    "ELECTROCO",
                    response.meterNumber(),
                    response.customerName(),
                    response.amountDue(),
                    response.currency(),
                    response.status()
            );
        } catch (RestClientResponseException ex) {
            if (ex.getStatusCode().is4xxClientError()) {
                return failedInquiry(ex.getResponseBodyAsString());
            }
            return unknownInquiry("ElectroCo returned HTTP " + ex.getStatusCode().value());
        } catch (RestClientException ex) {
            return unknownInquiry(ex.getMessage());
        }
    }

    @Override
    public BillerPayResponse pay(BillerPayRequest request) {
        ElectroPaymentRequest payload = new ElectroPaymentRequest(
                request.paymentReference(),
                request.customerReference(),
                request.amount()
        );
        try {
            ElectroPaymentResponse response = restClient.post()
                    .uri(baseUrl + "/api/v1/payments")
                    .body(payload)
                    .retrieve()
                    .body(ElectroPaymentResponse.class);
            if (response == null) {
                return response("UNKNOWN", null, "Empty payment response");
            }
            if ("SUCCESS".equalsIgnoreCase(response.status())) {
                return BillerAdapter.verifyTerminalResponse(
                        terminalResponse("SUCCESS", response.paymentRef(), response.message(), response),
                        request.paymentReference(),
                        request.amount(),
                        request.customerReference(),
                        request.currency()
                );
            }
            if ("FAILED".equalsIgnoreCase(response.status())) {
                return BillerAdapter.verifyTerminalResponse(
                        terminalResponse("FAILED", response.paymentRef(), response.message(), response),
                        request.paymentReference(),
                        request.amount(),
                        request.customerReference(),
                        request.currency()
                );
            }
            if ("PENDING".equalsIgnoreCase(response.status())) {
                return response("ACCEPTED", response.paymentRef(), response.message());
            }
            return response("UNKNOWN", response.paymentRef(), response.message());
        } catch (RestClientResponseException ex) {
            HttpStatusCode status = ex.getStatusCode();
            if (status.value() == 400) {
                return response("FAILED", request.paymentReference(),
                        readableError(ex.getResponseBodyAsString(), "ElectroCo payment rejected"));
            }
            return response("UNKNOWN", request.paymentReference(),
                    "ElectroCo returned HTTP " + status.value());
        } catch (RestClientException ex) {
            return response("UNKNOWN", request.paymentReference(), ex.getMessage());
        }
    }

    @Override
    public BillerPayResponse queryStatus(String paymentRef) {
        try {
            ElectroPaymentResponse response = restClient.get()
                    .uri(baseUrl + "/api/v1/payments/" + paymentRef)
                    .retrieve()
                    .body(ElectroPaymentResponse.class);
            if (response == null) {
                return response("UNKNOWN", paymentRef, "Empty status response");
            }
            if ("SUCCESS".equalsIgnoreCase(response.status())) {
                return BillerAdapter.verifyTerminalResponse(
                        terminalResponse("SUCCESS", response.paymentRef(), response.message(), response),
                        paymentRef,
                        null,
                        null,
                        null
                );
            }
            if ("FAILED".equalsIgnoreCase(response.status())) {
                return BillerAdapter.verifyTerminalResponse(
                        terminalResponse("FAILED", response.paymentRef(), response.message(), response),
                        paymentRef,
                        null,
                        null,
                        null
                );
            }
            if ("PENDING".equalsIgnoreCase(response.status())) {
                return response("ACCEPTED", response.paymentRef(), response.message());
            }
            return response("UNKNOWN", response.paymentRef(), response.message());
        } catch (RestClientResponseException ex) {
            return response("UNKNOWN", paymentRef,
                    "ElectroCo status lookup returned HTTP " + ex.getStatusCode().value());
        } catch (RestClientException ex) {
            return response("UNKNOWN", paymentRef, ex.getMessage());
        }
    }

    private BillerInquiryResponse unknownInquiry(String reason) {
        return new BillerInquiryResponse(
                "ELECTROCO", null, null, null, "EGP", "UNKNOWN:" + reason
        );
    }

    private BillerInquiryResponse failedInquiry(String reason) {
        return new BillerInquiryResponse(
                "ELECTROCO", null, null, null, "EGP",
                "FAILED:" + readableError(reason, "ElectroCo inquiry rejected")
        );
    }

    private BillerPayResponse response(String status, String reference, String message) {
        return new BillerPayResponse(status, reference, message);
    }

    private BillerPayResponse terminalResponse(
            String status,
            String reference,
            String message,
            ElectroPaymentResponse response
    ) {
        return new BillerPayResponse(
                status, reference, message, response.meterNumber(), response.amount(), response.currency()
        );
    }

    private static RestClient createRestClient() {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(10));
        factory.setReadTimeout(Duration.ofSeconds(10));
        return RestClient.builder().requestFactory(factory).build();
    }

    private static String stripTrailingSlash(String url) {
        return url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
    }

    private static String readableError(String body, String fallback) {
        if (body == null || body.isBlank()) {
            return fallback;
        }
        return body.replaceAll("\\s+", " ").trim();
    }

    public record ElectroBillResponse(
            String meterNumber,
            String customerName,
            BigDecimal amountDue,
            String currency,
            String status
    ) {}

    public record ElectroPaymentRequest(
            String paymentRef,
            String meterNumber,
            BigDecimal amount
    ) {}

    public record ElectroPaymentResponse(
            String paymentRef,
            String meterNumber,
            BigDecimal amount,
            String currency,
            String status,
            String message
    ) {}
}
