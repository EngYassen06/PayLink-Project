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
public class TopUpNetAdapter implements BillerAdapter {

    private final String baseUrl;
    private final String apiSecret;
    private final RestClient restClient;

    @Autowired
    public TopUpNetAdapter(
            @Value("${biller.topupnet.base-url:http://topupnet:9003}") String baseUrl,
            @Value("${biller.topupnet.api-secret:}") String apiSecret
    ) {
        this(baseUrl, apiSecret, createRestClient());
    }

    public TopUpNetAdapter(String baseUrl, String apiSecret, RestClient restClient) {
        this.baseUrl = stripTrailingSlash(baseUrl);
        this.apiSecret = apiSecret;
        this.restClient = restClient;
    }

    @Override
    public String getBillerCode() {
        return "TOPUPNET";
    }

    @Override
    public BillerInquiryResponse inquire(BillerInquiryRequest request) {
        return new BillerInquiryResponse(
                "TOPUPNET",
                request.customerReference(),
                null,
                request.amount(),
                "EGP",
                "ACCEPTED"
        );
    }

    @Override
    public void validateConfiguration() {
        if (apiSecret == null || apiSecret.isBlank()) {
            throw new IllegalStateException("TopUpNet API secret is not configured");
        }
    }

    @Override
    public BillerPayResponse pay(BillerPayRequest request) {
        validateConfiguration();
        TopUpRequest payload = new TopUpRequest(
                request.paymentReference(),
                request.customerReference(),
                request.amount()
        );
        try {
            TopUpResponse response = restClient.post()
                    .uri(baseUrl + "/api/v1/topups")
                    .header("X-API-Key", apiSecret)
                    .body(payload)
                    .retrieve()
                    .body(TopUpResponse.class);
            if (response == null) {
                return response("UNKNOWN", request.paymentReference(),
                        "Empty TopUpNet response");
            }
            if ("PENDING".equalsIgnoreCase(response.status())) {
                return response("ACCEPTED", response.paymentRef(), response.message());
            }
            if ("SUCCESS".equalsIgnoreCase(response.status())) {
                return BillerAdapter.verifyTerminalResponse(
                        terminalResponse("SUCCESS", response), request.paymentReference(),
                        request.amount(), request.customerReference(), request.currency()
                );
            }
            if ("FAILED".equalsIgnoreCase(response.status())) {
                return BillerAdapter.verifyTerminalResponse(
                        terminalResponse("FAILED", response), request.paymentReference(),
                        request.amount(), request.customerReference(), request.currency()
                );
            }
            return response("UNKNOWN", response.paymentRef(), response.message());
        } catch (RestClientResponseException ex) {
            HttpStatusCode status = ex.getStatusCode();
            if (status.value() == 400) {
                return response("FAILED", request.paymentReference(),
                        readableError(ex.getResponseBodyAsString(),
                                "TopUpNet payment rejected"));
            }
            return response("UNKNOWN", request.paymentReference(),
                    "TopUpNet returned HTTP " + status.value());
        } catch (RestClientException ex) {
            return response("UNKNOWN", request.paymentReference(), ex.getMessage());
        }
    }

    @Override
    public BillerPayResponse queryStatus(String paymentRef) {
        try {
            TopUpResponse response = restClient.get()
                    .uri(baseUrl + "/api/v1/topups/" + paymentRef)
                    .retrieve()
                    .body(TopUpResponse.class);
            if (response == null) {
                return response("UNKNOWN", paymentRef, "Empty TopUpNet status response");
            }
            if ("SUCCESS".equalsIgnoreCase(response.status())) {
                return BillerAdapter.verifyTerminalResponse(
                        terminalResponse("SUCCESS", response), paymentRef, null, null, null
                );
            }
            if ("FAILED".equalsIgnoreCase(response.status())) {
                return BillerAdapter.verifyTerminalResponse(
                        terminalResponse("FAILED", response), paymentRef, null, null, null
                );
            }
            if ("PENDING".equalsIgnoreCase(response.status())) {
                return response("ACCEPTED", response.paymentRef(), response.message());
            }
            return response("UNKNOWN", response.paymentRef(), response.message());
        } catch (RestClientResponseException ex) {
            return response("UNKNOWN", paymentRef,
                    "TopUpNet status lookup returned HTTP " + ex.getStatusCode().value());
        } catch (RestClientException ex) {
            return response("UNKNOWN", paymentRef, ex.getMessage());
        }
    }

    private BillerPayResponse response(String status, String reference, String message) {
        return new BillerPayResponse(status, reference, message);
    }

    private BillerPayResponse terminalResponse(String status, TopUpResponse response) {
        return new BillerPayResponse(
                status,
                response.paymentRef(),
                response.message(),
                response.phoneNumber(),
                response.amount(),
                response.currency()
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

    public record TopUpRequest(
            String paymentRef,
            String phoneNumber,
            BigDecimal amount
    ) {}

    public record TopUpResponse(
            String paymentRef,
            String phoneNumber,
            String operator,
            BigDecimal amount,
            String currency,
            String status,
            Boolean callbackDelivered,
            String message
    ) {}
}
