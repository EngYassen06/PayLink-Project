package com.paylink.paylink_backend.integration;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.time.Duration;
import java.util.HexFormat;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.util.UriUtils;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

@Component
public class ElectroCoAdapter implements BillerAdapter {

    public static final String SIGNATURE_HEADER = "X-ElectroCo-Signature";

    private final String baseUrl;
    private final String apiSecret;
    private final RestClient restClient;
    private final ObjectMapper objectMapper;

    @Autowired
    public ElectroCoAdapter(
            @Value("${biller.electroco.base-url:http://electroco:9001}") String baseUrl,
            @Value("${biller.electroco.api-secret:}") String apiSecret
    ) {
        this(baseUrl, apiSecret, createRestClient());
    }

    public ElectroCoAdapter(String baseUrl, String apiSecret, RestClient restClient) {
        this.baseUrl = stripTrailingSlash(baseUrl);
        this.apiSecret = apiSecret;
        this.restClient = restClient;
        this.objectMapper = new ObjectMapper();
    }

    @Override
    public String getBillerCode() {
        return "ELECTROCO";
    }

    @Override
    public void validateConfiguration() {
        if (apiSecret == null || apiSecret.isBlank()) {
            throw new IllegalStateException("ElectroCo API secret is not configured");
        }
    }

    @Override
    public BillerInquiryResponse inquire(BillerInquiryRequest request) {
        validateConfiguration();
        String encodedMeterId = UriUtils.encodePathSegment(
                request.customerReference(), StandardCharsets.UTF_8);
        String path = "/api/v2/bills/" + encodedMeterId;
        try {
            ElectroBillV2Response response = restClient.get()
                    .uri(baseUrl + "/api/v2/bills/{meterId}", request.customerReference())
                    .header(SIGNATURE_HEADER, signGet(path))
                    .retrieve()
                    .body(ElectroBillV2Response.class);
            if (response == null) {
                return unknownInquiry("Empty inquiry response");
            }
            return new BillerInquiryResponse(
                    "ELECTROCO",
                    response.meterId(),
                    response.subscriberName(),
                    fromPiasters(response.amountDuePiasters()),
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
        validateConfiguration();
        ElectroPaymentV2Request payload = new ElectroPaymentV2Request(
                request.paymentReference(),
                request.customerReference(),
                toPiasters(request.amount())
        );
        byte[] rawBody = serializePayload(payload);
        try {
            ElectroPaymentV2Response response = restClient.post()
                    .uri(baseUrl + "/api/v2/payments")
                    .contentType(MediaType.APPLICATION_JSON)
                    .header(SIGNATURE_HEADER, sign(rawBody))
                    .body(rawBody)
                    .retrieve()
                    .body(ElectroPaymentV2Response.class);
            if (response == null) {
                return response("UNKNOWN", null, "Empty payment response");
            }
            if ("SUCCESS".equalsIgnoreCase(response.status())) {
                return BillerAdapter.verifyTerminalResponse(
                        terminalResponse("SUCCESS", response.transactionRef(), response.message(), response),
                        request.paymentReference(),
                        request.amount(),
                        request.customerReference(),
                        request.currency()
                );
            }
            if ("FAILED".equalsIgnoreCase(response.status())) {
                return BillerAdapter.verifyTerminalResponse(
                        terminalResponse("FAILED", response.transactionRef(), response.message(), response),
                        request.paymentReference(),
                        request.amount(),
                        request.customerReference(),
                        request.currency()
                );
            }
            if ("PENDING".equalsIgnoreCase(response.status())) {
                return response("ACCEPTED", response.transactionRef(), response.message());
            }
            return response("UNKNOWN", response.transactionRef(), response.message());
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
        validateConfiguration();
        String encodedPaymentRef = UriUtils.encodePathSegment(paymentRef, StandardCharsets.UTF_8);
        String path = "/api/v2/payments/" + encodedPaymentRef;
        try {
            ElectroPaymentV2Response response = restClient.get()
                    .uri(baseUrl + "/api/v2/payments/{paymentRef}", paymentRef)
                    .header(SIGNATURE_HEADER, signGet(path))
                    .retrieve()
                    .body(ElectroPaymentV2Response.class);
            if (response == null) {
                return response("UNKNOWN", paymentRef, "Empty status response");
            }
            if ("SUCCESS".equalsIgnoreCase(response.status())) {
                return BillerAdapter.verifyTerminalResponse(
                        terminalResponse("SUCCESS", response.transactionRef(), response.message(), response),
                        paymentRef,
                        null,
                        null,
                        null
                );
            }
            if ("FAILED".equalsIgnoreCase(response.status())) {
                return BillerAdapter.verifyTerminalResponse(
                        terminalResponse("FAILED", response.transactionRef(), response.message(), response),
                        paymentRef,
                        null,
                        null,
                        null
                );
            }
            if ("PENDING".equalsIgnoreCase(response.status())) {
                return response("ACCEPTED", response.transactionRef(), response.message());
            }
            return response("UNKNOWN", response.transactionRef(), response.message());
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
            ElectroPaymentV2Response response
    ) {
        return new BillerPayResponse(
                status,
                reference,
                message,
                response.meterId(),
                fromPiasters(response.amountPiasters()),
                response.currency()
        );
    }

    private byte[] serializePayload(ElectroPaymentV2Request payload) {
        try {
            return objectMapper.writeValueAsBytes(payload);
        } catch (JacksonException ex) {
            throw new IllegalStateException("Failed to serialize ElectroCo v2 payment request", ex);
        }
    }

    private String signGet(String requestPath) {
        return sign(("GET:" + requestPath).getBytes(StandardCharsets.UTF_8));
    }

    private String sign(byte[] payload) {
        try {
            Mac hmac = Mac.getInstance("HmacSHA256");
            hmac.init(new SecretKeySpec(
                    apiSecret.getBytes(StandardCharsets.UTF_8),
                    "HmacSHA256"
            ));
            return HexFormat.of().formatHex(hmac.doFinal(payload));
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("Unable to sign ElectroCo request", ex);
        }
    }

    static long toPiasters(BigDecimal amountEgp) {
        if (amountEgp == null) {
            throw new IllegalArgumentException("ElectroCo amount is required");
        }
        return amountEgp.movePointRight(2).longValueExact();
    }

    static BigDecimal fromPiasters(Long piasters) {
        return piasters == null ? null : BigDecimal.valueOf(piasters, 2);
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

    public record ElectroBillV2Response(
            @JsonProperty("meter_id")
            String meterId,

            @JsonProperty("subscriber_name")
            String subscriberName,

            @JsonProperty("amount_due_piasters")
            Long amountDuePiasters,

            String currency,
            String status
    ) {}

    public record ElectroPaymentV2Request(
            @JsonProperty("transaction_ref")
            String transactionRef,

            @JsonProperty("meter_id")
            String meterId,

            @JsonProperty("amount_piasters")
            long amountPiasters
    ) {}

    public record ElectroPaymentV2Response(
            @JsonProperty("transaction_ref")
            String transactionRef,

            @JsonProperty("meter_id")
            String meterId,

            @JsonProperty("amount_piasters")
            Long amountPiasters,

            String currency,
            String status,
            String message
    ) {}
}
