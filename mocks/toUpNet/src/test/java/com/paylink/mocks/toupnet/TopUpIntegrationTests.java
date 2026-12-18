package com.paylink.mocks.toupnet;

import com.paylink.mocks.toupnet.common.FailureMode;
import com.paylink.mocks.toupnet.config.SimulationConfig;
import com.paylink.mocks.toupnet.dtos.TopUpRequest;
import com.paylink.mocks.toupnet.dtos.TopUpResponse;
import com.paylink.mocks.toupnet.repositories.TopUpRepository;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;

import java.net.InetSocketAddress;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "TOPUPNET_API_SECRET=test-api-secret",
                "TOPUPNET_CALLBACK_SECRET=test-callback-secret"
        }
)
class TopUpIntegrationTests {

    private static final List<CapturedCallback> CALLBACKS = new CopyOnWriteArrayList<>();
    private static final HttpServer CALLBACK_RECEIVER = startCallbackReceiver();

    @LocalServerPort
    private int port;

    @Autowired
    private TopUpRepository topUpRepository;

    @Autowired
    private SimulationConfig simulationConfig;

    private RestClient client;

    @DynamicPropertySource
    static void callbackProperties(DynamicPropertyRegistry registry) {
        registry.add(
                "TOPUPNET_CALLBACK_URL",
                () -> "http://127.0.0.1:" + CALLBACK_RECEIVER.getAddress().getPort()
                        + "/api/callbacks/topupnet"
        );
    }

    @AfterAll
    static void stopCallbackReceiver() {
        CALLBACK_RECEIVER.stop(0);
    }

    @BeforeEach
    void setUp() {
        topUpRepository.clear();
        simulationConfig.reset();
        CALLBACKS.clear();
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
                .header("X-API-Key", "test-api-secret")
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
        client.post().uri("/api/v1/topups").header("X-API-Key", "test-api-secret")
                .body(req1).retrieve().toBodilessEntity();

        TopUpRequest reqConflict = new TopUpRequest("PL-TOP-200", "01112345678", new BigDecimal("99.00"), "http://localhost:8080/cb");

        HttpClientErrorException ex = assertThrows(HttpClientErrorException.class, () ->
                client.post().uri("/api/v1/topups").header("X-API-Key", "test-api-secret")
                        .body(reqConflict).retrieve().toBodilessEntity()
        );
        assertEquals(HttpStatus.CONFLICT, ex.getStatusCode());
    }

    @Test
    void testAlwaysFailMode() throws InterruptedException {
        simulationConfig.setFailureMode(FailureMode.ALWAYS_FAIL);

        TopUpRequest req = new TopUpRequest("PL-TOP-300", "01212345678", new BigDecimal("30.00"), "http://localhost:8080/cb");
        client.post().uri("/api/v1/topups").header("X-API-Key", "test-api-secret")
                .body(req).retrieve().toBodilessEntity();

        Thread.sleep(2000);

        TopUpResponse status = client.get().uri("/api/v1/topups/PL-TOP-300").retrieve().body(TopUpResponse.class);
        assertNotNull(status);
        assertEquals("FAILED", status.status());
    }

    @Test
    void testInitiationRequiresApiKeyAndIgnoresCallerCallbackUrl() throws Exception {
        simulationConfig.setDelayMs(0L);
        AtomicInteger attackerRequests = new AtomicInteger();
        HttpServer attacker = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        attacker.createContext("/", exchange -> {
            attackerRequests.incrementAndGet();
            exchange.sendResponseHeaders(200, -1);
            exchange.close();
        });
        attacker.start();

        try {
            String attackerUrl = "http://127.0.0.1:" + attacker.getAddress().getPort() + "/callback";
            TopUpRequest request = new TopUpRequest(
                    "PL-TOP-AUTH",
                    "01012345678",
                    new BigDecimal("50.00"),
                    attackerUrl
            );

            HttpClientErrorException unauthorized = assertThrows(
                    HttpClientErrorException.class,
                    () -> client.post().uri("/api/v1/topups").body(request)
                            .retrieve().toBodilessEntity()
            );
            assertEquals(HttpStatus.UNAUTHORIZED, unauthorized.getStatusCode());
            assertTrue(topUpRepository.findByPaymentRef("PL-TOP-AUTH").isEmpty());

            ResponseEntity<TopUpResponse> accepted = client.post()
                    .uri("/api/v1/topups")
                    .header("X-API-Key", "test-api-secret")
                    .body(request)
                    .retrieve()
                    .toEntity(TopUpResponse.class);
            assertEquals(HttpStatus.ACCEPTED, accepted.getStatusCode());

            waitForCallback("PL-TOP-AUTH", 1);
            assertEquals(1, callbacksFor("PL-TOP-AUTH").size());
            assertEquals(0, attackerRequests.get());
        } finally {
            attacker.stop(0);
        }
    }

    @Test
    void testCallbackReplayDeliversIdenticalPayloadWithoutChangingTransaction() throws Exception {
        simulationConfig.setDelayMs(0L);

        TopUpRequest req = new TopUpRequest(
                "PL-TOP-REPLAY",
                "01012345678",
                new BigDecimal("50.00"),
                "http://127.0.0.1:9/untrusted"
        );
        client.post().uri("/api/v1/topups").header("X-API-Key", "test-api-secret")
                .body(req).retrieve().toBodilessEntity();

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
        waitForCallback("PL-TOP-REPLAY", 1);
        assertEquals(1, callbacksFor("PL-TOP-REPLAY").size());

        client.post()
                .uri("/api/v1/topups/PL-TOP-REPLAY/callback")
                .retrieve()
                .toBodilessEntity();

        waitForCallback("PL-TOP-REPLAY", 2);
        List<CapturedCallback> callbacks = callbacksFor("PL-TOP-REPLAY");
        assertEquals(2, callbacks.size());
        assertEquals(callbacks.get(0).body(), callbacks.get(1).body());
        assertNotNull(callbacks.get(0).signature());
        assertEquals(callbacks.get(0).signature(), callbacks.get(1).signature());

        var txAfter = topUpRepository.findByPaymentRef("PL-TOP-REPLAY").orElseThrow();
        assertEquals(statusBefore, txAfter.getStatus());
        assertEquals(completedAtBefore, txAfter.getCompletedAt());
        assertEquals(callbackPayloadBefore, txAfter.getCallbackPayload());
    }

    private static HttpServer startCallbackReceiver() {
        try {
            HttpServer receiver = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            receiver.createContext("/api/callbacks/topupnet", exchange -> {
                byte[] body = exchange.getRequestBody().readAllBytes();
                CALLBACKS.add(new CapturedCallback(
                        new String(body, StandardCharsets.UTF_8),
                        exchange.getRequestHeaders().getFirst("X-Callback-Signature")
                ));
                exchange.sendResponseHeaders(200, -1);
                exchange.close();
            });
            receiver.start();
            return receiver;
        } catch (java.io.IOException ex) {
            throw new ExceptionInInitializerError(ex);
        }
    }

    private static List<CapturedCallback> callbacksFor(String paymentRef) {
        String marker = "\"paymentRef\":\"" + paymentRef + "\"";
        return CALLBACKS.stream().filter(callback -> callback.body().contains(marker)).toList();
    }

    private static void waitForCallback(String paymentRef, int expectedCount) throws InterruptedException {
        for (int i = 0; i < 100 && callbacksFor(paymentRef).size() < expectedCount; i++) {
            Thread.sleep(20);
        }
    }

    private record CapturedCallback(String body, String signature) {
    }
}