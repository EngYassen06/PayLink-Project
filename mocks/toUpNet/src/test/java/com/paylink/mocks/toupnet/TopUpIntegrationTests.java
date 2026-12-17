package com.paylink.mocks.toupnet;

import com.paylink.mocks.toupnet.common.FailureMode;
import com.paylink.mocks.toupnet.config.SimulationConfig;
import com.paylink.mocks.toupnet.dtos.TopUpRequest;
import com.paylink.mocks.toupnet.dtos.TopUpResponse;
import com.paylink.mocks.toupnet.repositories.TopUpRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;

import java.math.BigDecimal;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "TOPUPNET_CALLBACK_SECRET=test-callback-secret"
)
class TopUpIntegrationTests {

    @LocalServerPort
    private int port;

    @Autowired
    private TopUpRepository topUpRepository;

    @Autowired
    private SimulationConfig simulationConfig;

    private RestClient client;

    @BeforeEach
    void setUp() {
        topUpRepository.clear();
        simulationConfig.reset();
        client = RestClient.create("http://localhost:" + port);
    }

    @Test
    void testAsyncTopUpFlowAndStatusFallback() throws InterruptedException {
        TopUpRequest req = new TopUpRequest(
                "PL-TOP-100",
                "01012345678",
                new BigDecimal("50.00"),
                "http://localhost:" + port + "/health"
        );

        ResponseEntity<TopUpResponse> accepted = client.post()
                .uri("/api/v1/topups")
                .body(req)
                .retrieve()
                .toEntity(TopUpResponse.class);

        assertEquals(HttpStatus.ACCEPTED, accepted.getStatusCode());
        assertNotNull(accepted.getBody());
        assertEquals("PENDING", accepted.getBody().status());

        Thread.sleep(2000);

        TopUpResponse finalStatus = client.get()
                .uri("/api/v1/topups/PL-TOP-100")
                .retrieve()
                .body(TopUpResponse.class);

        assertNotNull(finalStatus);
        assertEquals("SUCCESS", finalStatus.status());
        assertEquals("VODAFONE", finalStatus.operator());
    }

    @Test
    void testIdempotencyConflict() {
        TopUpRequest req1 = new TopUpRequest("PL-TOP-200", "01112345678", new BigDecimal("20.00"), "http://localhost:8080/cb");
        client.post().uri("/api/v1/topups").body(req1).retrieve().toBodilessEntity();

        TopUpRequest reqConflict = new TopUpRequest("PL-TOP-200", "01112345678", new BigDecimal("99.00"), "http://localhost:8080/cb");

        HttpClientErrorException ex = assertThrows(HttpClientErrorException.class, () ->
                client.post().uri("/api/v1/topups").body(reqConflict).retrieve().toBodilessEntity()
        );
        assertEquals(HttpStatus.CONFLICT, ex.getStatusCode());
    }

    @Test
    void testAlwaysFailMode() throws InterruptedException {
        simulationConfig.setFailureMode(FailureMode.ALWAYS_FAIL);

        TopUpRequest req = new TopUpRequest("PL-TOP-300", "01212345678", new BigDecimal("30.00"), "http://localhost:8080/cb");
        client.post().uri("/api/v1/topups").body(req).retrieve().toBodilessEntity();

        Thread.sleep(2000);

        TopUpResponse status = client.get().uri("/api/v1/topups/PL-TOP-300").retrieve().body(TopUpResponse.class);
        assertNotNull(status);
        assertEquals("FAILED", status.status());
    }

    @Test
    void testCallbackReplayDeliversIdenticalPayloadWithoutChangingTransaction() throws Exception {
        simulationConfig.setDelayMs(0L);

        List<String> receivedBodies = new ArrayList<>();
        List<String> receivedSignatures = new ArrayList<>();
        HttpServer receiver = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        receiver.createContext("/api/callbacks/topup", exchange -> {
            byte[] body = exchange.getRequestBody().readAllBytes();
            synchronized (receivedBodies) {
                receivedBodies.add(new String(body, StandardCharsets.UTF_8));
                receivedSignatures.add(exchange.getRequestHeaders().getFirst("X-Callback-Signature"));
            }
            exchange.sendResponseHeaders(200, 0);
            exchange.close();
        });
        receiver.start();

        String callbackUrl = "http://127.0.0.1:" + receiver.getAddress().getPort() + "/api/callbacks/topup";
        TopUpRequest req = new TopUpRequest(
                "PL-TOP-REPLAY",
                "01012345678",
                new BigDecimal("50.00"),
                callbackUrl
        );
        client.post().uri("/api/v1/topups").body(req).retrieve().toBodilessEntity();

        TopUpResponse completed = null;
        for (int i = 0; i < 50 && (completed == null || !"SUCCESS".equals(completed.status())); i++) {
            Thread.sleep(20);
            completed = client.get().uri("/api/v1/topups/PL-TOP-REPLAY")
                    .retrieve().body(TopUpResponse.class);
        }
        assertEquals("SUCCESS", completed.status());

        var txBefore = topUpRepository.findByPaymentRef("PL-TOP-REPLAY").orElseThrow();
        var statusBefore = txBefore.getStatus();
        var completedAtBefore = txBefore.getCompletedAt();
        var callbackPayloadBefore = txBefore.getCallbackPayload();
        assertEquals(1, receivedBodies.size());

        client.post()
                .uri("/api/v1/topups/PL-TOP-REPLAY/callback")
                .retrieve()
                .toBodilessEntity();

        for (int i = 0; i < 50 && receivedBodies.size() < 2; i++) {
            Thread.sleep(20);
        }
        assertEquals(2, receivedBodies.size());
        assertEquals(receivedBodies.get(0), receivedBodies.get(1));
        assertNotNull(receivedSignatures.get(0));
        assertEquals(receivedSignatures.get(0), receivedSignatures.get(1));

        var txAfter = topUpRepository.findByPaymentRef("PL-TOP-REPLAY").orElseThrow();
        assertEquals(statusBefore, txAfter.getStatus());
        assertEquals(completedAtBefore, txAfter.getCompletedAt());
        assertEquals(callbackPayloadBefore, txAfter.getCallbackPayload());
        receiver.stop(0);
    }
}