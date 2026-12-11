package com.paylink.mocks.electroco;

import com.paylink.mocks.electroco.common.FailureMode;
import com.paylink.mocks.electroco.config.SimulationConfig;
import com.paylink.mocks.electroco.models.ElectricityMeter;
import com.paylink.mocks.electroco.repositories.ElectricityMeterRepository;
import com.paylink.mocks.electroco.services.ElectricityBillingService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import org.springframework.test.annotation.DirtiesContext;

@SpringBootTest
@DirtiesContext(classMode = DirtiesContext.ClassMode.BEFORE_EACH_TEST_METHOD)
class ElectrocoIntegrationTests {
    private MockMvc mockMvc;

    @Autowired
    private WebApplicationContext webApplicationContext;

    @Autowired
    private ElectricityBillingService billingService;

    @Autowired
    private ElectricityMeterRepository meterRepository;

    @Autowired
    private SimulationConfig simulationConfig;

    @BeforeEach
    void resetState() {
        this.mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext).build();
        simulationConfig.setDelayMs(0);
        simulationConfig.setFailureMode(FailureMode.NORMAL);
        meterRepository.save(new ElectricityMeter("TEST-100", "Test User", new BigDecimal("100"), new BigDecimal("400")));
    }

    @Test
    void testTieredBillCalculation() {
        // 300 kWh = (100 * 0.68) + (150 * 0.78) + (50 * 0.95) = 68 + 117 + 47.5 = 232.50
        assertEquals(new BigDecimal("232.50"), billingService.calculateBill(new BigDecimal("300")));
        assertEquals(new BigDecimal("68.00"), billingService.calculateBill(new BigDecimal("100")));
    }

    @Test
    void testBillInquirySuccessAndNotFound() throws Exception {
        mockMvc.perform(get("/api/v1/bills/TEST-100"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.meterNumber").value("TEST-100"))
                .andExpect(jsonPath("$.amountDue").value(232.50))
                .andExpect(jsonPath("$.status").value("UNPAID"));

        mockMvc.perform(get("/api/v1/bills/UNKNOWN-999"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404));
    }

    @Test
    void testPaymentFlowIdempotencyConflictAndDoublePayPrevention() throws Exception {
        String validPayload = """
                {"paymentRef": "REF-001", "meterNumber": "TEST-100", "amount": 232.50}
                """;

        // 1. First payment -> 200 SUCCESS
        mockMvc.perform(post("/api/v1/payments")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(validPayload))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SUCCESS"));

        // 2. Exact retry (Idempotency) -> 200 SUCCESS
        mockMvc.perform(post("/api/v1/payments")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(validPayload))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SUCCESS"));

        // 3. Same ref with different amount -> 409 Conflict
        String conflictPayload = """
                {"paymentRef": "REF-001", "meterNumber": "TEST-100", "amount": 100.00}
                """;
        mockMvc.perform(post("/api/v1/payments")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(conflictPayload))
                .andExpect(status().isConflict());

        // 4. New ref for already paid bill -> 400 Bad Request
        String doublePayPayload = """
                {"paymentRef": "REF-002", "meterNumber": "TEST-100", "amount": 232.50}
                """;
        mockMvc.perform(post("/api/v1/payments")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(doublePayPayload))
                .andExpect(status().isBadRequest());
    }

    @Test
    void testAlwaysFailSimulationAndSettlement() throws Exception {
        meterRepository.save(new ElectricityMeter("TEST-200", "Fail User", new BigDecimal("0"), new BigDecimal("100")));
        simulationConfig.setFailureMode(FailureMode.ALWAYS_FAIL);

        String payload = """
                {"paymentRef": "REF-FAIL-1", "meterNumber": "TEST-200", "amount": 68.00}
                """;

        mockMvc.perform(post("/api/v1/payments")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("FAILED"));

        mockMvc.perform(get("/api/v1/settlement"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.failedTransactions").isNumber());
    }
}