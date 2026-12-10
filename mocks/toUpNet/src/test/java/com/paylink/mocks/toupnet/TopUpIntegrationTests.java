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

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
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
}