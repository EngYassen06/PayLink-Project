package com.paylink.mocks.aquaco;

import com.paylink.mocks.aquaco.common.FailureMode;
import com.paylink.mocks.aquaco.config.SimulationConfig;
import com.paylink.mocks.aquaco.dtos.PayWaterBillRequest;
import com.paylink.mocks.aquaco.dtos.PayWaterBillResponse;
import com.paylink.mocks.aquaco.dtos.SettlementResponse;
import com.paylink.mocks.aquaco.dtos.WaterBillResponse;
import com.paylink.mocks.aquaco.repositories.WaterBillRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.RestClient;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class AquaIntegrationTests {

    @LocalServerPort
    private int port;

    @Autowired
    private WaterBillRepository repository;

    @Autowired
    private SimulationConfig simulationConfig;

    private RestClient client;

    @BeforeEach
    void setUp() {
        repository.seed();
        simulationConfig.reset();
        client = RestClient.create("http://localhost:" + port);
    }

    @Test
    void testGetAndPayWaterBillWithIdempotencyAndSettlement() {
        WaterBillResponse bill = client.get()
                .uri("/api/v1/bills/WTR-1001")
                .retrieve()
                .body(WaterBillResponse.class);

        assertNotNull(bill);
        assertEquals("AQ-BILL-001", bill.billId());
        assertEquals("UNPAID", bill.status());

        PayWaterBillRequest payReq = new PayWaterBillRequest("PL-WTR-001", new BigDecimal("145.50"));
        PayWaterBillResponse paid = client.post()
                .uri("/api/v1/bills/AQ-BILL-001/pay")
                .body(payReq)
                .retrieve()
                .body(PayWaterBillResponse.class);

        assertNotNull(paid);
        assertEquals("PAID", paid.status());

        PayWaterBillResponse idempotent = client.post()
                .uri("/api/v1/bills/AQ-BILL-001/pay")
                .body(payReq)
                .retrieve()
                .body(PayWaterBillResponse.class);
        assertEquals("PAID", idempotent.status());

        PayWaterBillRequest conflictReq = new PayWaterBillRequest("PL-WTR-999", new BigDecimal("145.50"));
        HttpClientErrorException ex = assertThrows(HttpClientErrorException.class, () ->
                client.post().uri("/api/v1/bills/AQ-BILL-001/pay").body(conflictReq).retrieve().toBodilessEntity()
        );
        assertEquals(HttpStatus.CONFLICT, ex.getStatusCode());

        SettlementResponse settlement = client.get()
                .uri("/api/v1/settlement")
                .retrieve()
                .body(SettlementResponse.class);
        assertNotNull(settlement);
        assertEquals(1, settlement.totalPaidBills());
        assertEquals(0, new BigDecimal("145.50").compareTo(settlement.totalCollectedAmount()));
    }

    @Test
    void testAlwaysFailSimulationMode() {
        simulationConfig.setFailureMode(FailureMode.ALWAYS_FAIL);

        HttpServerErrorException ex = assertThrows(HttpServerErrorException.class, () ->
                client.get().uri("/api/v1/bills/WTR-1001").retrieve().toBodilessEntity()
        );
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, ex.getStatusCode());
    }
}