package com.paylink.mocks.toupnet.services;

import com.paylink.mocks.toupnet.common.FailureMode;
import com.paylink.mocks.toupnet.config.SimulationConfig;
import com.paylink.mocks.toupnet.dtos.TopUpCallbackPayload;
import com.paylink.mocks.toupnet.models.TopUpTransaction;
import com.paylink.mocks.toupnet.models.enums.TopUpStatus;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import java.time.Instant;

@Service
public class TopUpAsyncWorker {

    private static final Logger log = LoggerFactory.getLogger(TopUpAsyncWorker.class);
    private final SimulationConfig simulationConfig;
    private final RestClient restClient;

    public TopUpAsyncWorker(SimulationConfig simulationConfig) {
        this.simulationConfig = simulationConfig;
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

            restClient.post()
                    .uri(tx.getCallbackUrl())
                    .body(payload)
                    .retrieve()
                    .toBodilessEntity();

            tx.setCallbackDelivered(true);
            log.info("Callback delivered for paymentRef={} with status={}", tx.getPaymentRef(), tx.getStatus());

        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (Exception ex) {
            log.warn("Failed to deliver callback to {} for paymentRef={}: {}", tx.getCallbackUrl(), tx.getPaymentRef(), ex.getMessage());
        }
    }
}