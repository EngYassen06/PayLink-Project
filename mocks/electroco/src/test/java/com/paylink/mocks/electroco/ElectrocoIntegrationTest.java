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
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.HexFormat;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = "electroco.api.secret=test-electroco-secret")
@DirtiesContext(classMode = DirtiesContext.ClassMode.BEFORE_EACH_TEST_METHOD)
class ElectrocoIntegrationTest {

    private static final String API_SECRET = "test-electroco-secret";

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
    void testBillInquirySuccessNotFoundAndSignatureRejection() throws Exception {
        // Missing signature -> 401
        mockMvc.perform(get("/api/v2/bills/TEST-100"))
                .andExpect(status().isUnauthorized());

        // Invalid signature -> 401
        mockMvc.perform(get("/api/v2/bills/TEST-100")
                        .header("X-ElectroCo-Signature", "00".repeat(32)))
                .andExpect(status().isUnauthorized());

        // Valid signature -> 200 with v2 fields and piasters
        mockMvc.perform(get("/api/v2/bills/TEST-100")
                        .header("X-ElectroCo-Signature", signGet("/api/v2/bills/TEST-100")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.meter_id").value("TEST-100"))
                .andExpect(jsonPath("$.subscriber_name").value("Test User"))
                .andExpect(jsonPath("$.amount_due_piasters").value(23250))
                .andExpect(jsonPath("$.currency").value("EGP"))
                .andExpect(jsonPath("$.status").value("UNPAID"));

        mockMvc.perform(get("/api/v2/bills/UNKNOWN-999")
                        .header("X-ElectroCo-Signature", signGet("/api/v2/bills/UNKNOWN-999")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404));
    }

    @Test
    void testPaymentFlowIdempotencyConflictDoublePayAndStatusLookup() throws Exception {
        byte[] validPayload = """
                {"transaction_ref": "REF-001", "meter_id": "TEST-100", "amount_piasters": 23250}
                """.getBytes(StandardCharsets.UTF_8);

        // Missing signature -> 401
        mockMvc.perform(post("/api/v2/payments")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(validPayload))
                .andExpect(status().isUnauthorized());

        // 1. First payment -> 200 SUCCESS
        mockMvc.perform(post("/api/v2/payments")
                        .header("X-ElectroCo-Signature", sign(validPayload))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(validPayload))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.transaction_ref").value("REF-001"))
                .andExpect(jsonPath("$.meter_id").value("TEST-100"))
                .andExpect(jsonPath("$.amount_piasters").value(23250))
                .andExpect(jsonPath("$.status").value("SUCCESS"));

        // 2. Exact retry (Idempotency) -> 200 SUCCESS
        mockMvc.perform(post("/api/v2/payments")
                        .header("X-ElectroCo-Signature", sign(validPayload))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(validPayload))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SUCCESS"));

        // 3. Status lookup (missing signature -> 401, valid -> 200)
        mockMvc.perform(get("/api/v2/payments/REF-001"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/api/v2/payments/REF-001")
                        .header("X-ElectroCo-Signature", signGet("/api/v2/payments/REF-001")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.transaction_ref").value("REF-001"))
                .andExpect(jsonPath("$.amount_piasters").value(23250))
                .andExpect(jsonPath("$.status").value("SUCCESS"));

        // 4. Same ref with different amount -> 409 Conflict
        byte[] conflictPayload = """
                {"transaction_ref": "REF-001", "meter_id": "TEST-100", "amount_piasters": 10000}
                """.getBytes(StandardCharsets.UTF_8);
        mockMvc.perform(post("/api/v2/payments")
                        .header("X-ElectroCo-Signature", sign(conflictPayload))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(conflictPayload))
                .andExpect(status().isConflict());

        // 5. New ref for already paid bill -> 400 Bad Request
        byte[] doublePayPayload = """
                {"transaction_ref": "REF-002", "meter_id": "TEST-100", "amount_piasters": 23250}
                """.getBytes(StandardCharsets.UTF_8);
        mockMvc.perform(post("/api/v2/payments")
                        .header("X-ElectroCo-Signature", sign(doublePayPayload))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(doublePayPayload))
                .andExpect(status().isBadRequest());
    }

    @Test
    void testAlwaysFailSimulationAndSettlement() throws Exception {
        meterRepository.save(new ElectricityMeter("TEST-200", "Fail User", new BigDecimal("0"), new BigDecimal("100")));
        simulationConfig.setFailureMode(FailureMode.ALWAYS_FAIL);

        byte[] payload = """
                {"transaction_ref": "REF-FAIL-1", "meter_id": "TEST-200", "amount_piasters": 6800}
                """.getBytes(StandardCharsets.UTF_8);

        mockMvc.perform(post("/api/v2/payments")
                        .header("X-ElectroCo-Signature", sign(payload))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("FAILED"));

        mockMvc.perform(get("/api/v1/settlement"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.failedTransactions").isNumber());
    }

    private static String signGet(String path) throws Exception {
        return sign(("GET:" + path).getBytes(StandardCharsets.UTF_8));
    }

    private static String sign(byte[] payload) throws Exception {
        Mac hmac = Mac.getInstance("HmacSHA256");
        hmac.init(new SecretKeySpec(API_SECRET.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        return HexFormat.of().formatHex(hmac.doFinal(payload));
    }
}
