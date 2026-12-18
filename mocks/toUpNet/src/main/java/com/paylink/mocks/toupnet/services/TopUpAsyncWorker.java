package com.paylink.mocks.toupnet.services;

import com.paylink.mocks.toupnet.common.FailureMode;
import com.paylink.mocks.toupnet.config.SimulationConfig;
import com.paylink.mocks.toupnet.dtos.TopUpCallbackPayload;
import com.paylink.mocks.toupnet.models.TopUpTransaction;
import com.paylink.mocks.toupnet.models.enums.TopUpStatus;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.time.Instant;
import java.util.HexFormat;

@Service
public class TopUpAsyncWorker {

    private static final Logger log = LoggerFactory.getLogger(TopUpAsyncWorker.class);
    private final SimulationConfig simulationConfig;
    private final RestClient restClient;
    private final ObjectMapper objectMapper;
    private final String callbackSecret;
    private final String callbackUrl;

    public TopUpAsyncWorker(
            SimulationConfig simulationConfig,
            ObjectMapper objectMapper,
            @Value("${biller.topupnet.callback-secret:}") String callbackSecret,
            @Value("${biller.topupnet.callback-url:http://app:8080/api/callbacks/topupnet}")
            String callbackUrl
    ) {
        this.simulationConfig = simulationConfig;
        this.objectMapper = objectMapper;
        this.callbackSecret = callbackSecret;
        this.callbackUrl = callbackUrl;
        this.restClient = RestClient.create();
    }

    @Async
    public void executeTopUpAndCallback(TopUpTransaction tx) {
        try {
            long delay = simulationConfig.getDelayMs();
            Thread.sleep(delay);

            if (simulationConfig.getFailureMode() == FailureMode.ALWAYS_FAIL) {
                tx.setStatus(TopUpStatus.FAILED);
                tx.setFailureReason("Simulated carrier failure");
            } else {
                tx.setStatus(TopUpStatus.SUCCESS);
            }
            tx.setCompletedAt(Instant.now());

            String callbackStatus = tx.getStatus() == TopUpStatus.SUCCESS ? "success" : "failed";
            TopUpCallbackPayload payload = new TopUpCallbackPayload(
                    tx.getPaymentRef(),
                    tx.getPhoneNumber(),
                    tx.getOperator(),
                    tx.getAmount(),
                    "EGP",
                    callbackStatus,
                    tx.getFailureReason(),
                    tx.getCompletedAt()
            );
            tx.setCallbackPayload(payload);
            deliverCallback(tx, payload);

            tx.setCallbackDelivered(true);
            log.info("Callback delivered for paymentRef={} with status={}", tx.getPaymentRef(), tx.getStatus());

        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (Exception ex) {
            log.warn("Failed to deliver callback to {} for paymentRef={}: {}", callbackUrl, tx.getPaymentRef(), ex.getMessage());
        }
    }

    public void replayCallback(TopUpTransaction tx) {
        deliverCallback(tx, tx.getCallbackPayload());
    }

    private void deliverCallback(TopUpTransaction tx, TopUpCallbackPayload payload) {
        if (callbackSecret.isBlank()) {
            throw new IllegalStateException("TopUpNet callback secret is not configured");
        }

        byte[] body;
        try {
            body = objectMapper.writeValueAsBytes(payload);
        } catch (JacksonException ex) {
            throw new IllegalStateException("Unable to serialize TopUpNet callback", ex);
        }

        restClient.post()
                .uri(callbackUrl)
                .contentType(MediaType.APPLICATION_JSON)
                .header("X-Callback-Signature", sign(body))
                .body(body)
                .retrieve()
                .toBodilessEntity();
    }

    private String sign(byte[] body) {
        try {
            Mac hmac = Mac.getInstance("HmacSHA256");
            hmac.init(new SecretKeySpec(
                    callbackSecret.getBytes(StandardCharsets.UTF_8),
                    "HmacSHA256"
            ));
            return HexFormat.of().formatHex(hmac.doFinal(body));
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("Unable to sign TopUpNet callback", ex);
        }
    }
}