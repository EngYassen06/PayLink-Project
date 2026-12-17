package com.paylink.paylink_backend.payment;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.paylink.paylink_backend.auth.JwtService;
import com.paylink.paylink_backend.common.entity.Biller;
import com.paylink.paylink_backend.common.entity.BillerService;
import com.paylink.paylink_backend.common.entity.Payment;
import com.paylink.paylink_backend.common.entity.User;
import com.paylink.paylink_backend.common.exception.FraudCheckException;
import com.paylink.paylink_backend.payment.controller.PaymentController;
import com.paylink.paylink_backend.payment.dtos.PaymentCreationResult;
import com.paylink.paylink_backend.payment.dtos.PaymentRequest;
import com.paylink.paylink_backend.payment.dtos.PaymentResponse;
import com.paylink.paylink_backend.payment.service.PaymentService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(PaymentController.class)
@AutoConfigureMockMvc(addFilters = false)
class PaymentControllerTest {

    @Autowired
    private MockMvc mockMvc;

    private final ObjectMapper objectMapper = new ObjectMapper();

    @MockitoBean
    private PaymentService paymentService;

    @MockitoBean
    private JwtService jwtService;

    private Authentication auth;
    private PaymentResponse sampleResponse;

    private static final String EMAIL = "sara@paylink.com";
    private static final String IDEMPOTENCY_KEY = "idem-key-123";

    @BeforeEach
    void setUp() {
        auth = new UsernamePasswordAuthenticationToken(EMAIL, null, List.of());

        User customer = new User();
        customer.setUserId(1);
        customer.setEmail(EMAIL);

        Biller biller = new Biller();
        biller.setCode("ELECTRO");

        BillerService service = new BillerService();
        service.setBiller(biller);

        Payment payment = new Payment();
        payment.setId(100L);
        payment.setPaymentReference("PAY-12345");
        payment.setIdempotencyKey(IDEMPOTENCY_KEY);
        payment.setStatus("Completed");
        payment.setBillAmount(new BigDecimal("350.00"));
        payment.setFeeAmount(new BigDecimal("2.50"));
        payment.setCustomer(customer);
        payment.setService(service);
        payment.setCreatedAt(Instant.now());
        payment.setUpdatedAt(Instant.now());

        sampleResponse = PaymentResponse.from(payment);
    }

    @Test
    void createPayment_validRequest_returns201Created() throws Exception {
        PaymentRequest request = new PaymentRequest(
                10,
                new BigDecimal("350.00"),
                null,
                Map.of()
        );

        when(paymentService.createPaymentWithStatus(eq(IDEMPOTENCY_KEY), any(PaymentRequest.class), eq(EMAIL)))
                .thenReturn(new PaymentCreationResult(sampleResponse, true));

        mockMvc.perform(post("/api/payments")
                        .header("Idempotency-Key", IDEMPOTENCY_KEY)
                        .principal(auth)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.paymentReference").value("PAY-12345"))
                .andExpect(jsonPath("$.status").value("Completed"));
    }

    @Test
    void createPayment_duplicateIdempotencyKey_returns200Ok() throws Exception {
        PaymentRequest request = new PaymentRequest(
                10,
                new BigDecimal("350.00"),
                null,
                Map.of()
        );

        when(paymentService.createPaymentWithStatus(eq(IDEMPOTENCY_KEY), any(PaymentRequest.class), eq(EMAIL)))
                .thenReturn(new PaymentCreationResult(sampleResponse, false));

        mockMvc.perform(post("/api/payments")
                        .header("Idempotency-Key", IDEMPOTENCY_KEY)
                        .principal(auth)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paymentReference").value("PAY-12345"))
                .andExpect(jsonPath("$.status").value("Completed"));
    }

    @Test
    void createPayment_fraudCheckFails_returns422UnprocessableEntity() throws Exception {
        PaymentRequest request = new PaymentRequest(
                10,
                new BigDecimal("6000.00"),
                null,
                Map.of()
        );

        when(paymentService.createPaymentWithStatus(eq(IDEMPOTENCY_KEY), any(PaymentRequest.class), eq(EMAIL)))
                .thenThrow(new FraudCheckException("DAILY_LIMIT_EXCEEDED", "Payment exceeds the daily limit of 5000"));

        mockMvc.perform(post("/api/payments")
                        .header("Idempotency-Key", IDEMPOTENCY_KEY)
                        .principal(auth)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error").value("DAILY_LIMIT_EXCEEDED"))
                .andExpect(jsonPath("$.message").value("Payment exceeds the daily limit of 5000"));
    }

    @Test
    void createPayment_illegalState_returns409Conflict() throws Exception {
        PaymentRequest request = new PaymentRequest(
                10,
                new BigDecimal("350.00"),
                null,
                Map.of()
        );

        when(paymentService.createPaymentWithStatus(eq(IDEMPOTENCY_KEY), any(PaymentRequest.class), eq(EMAIL)))
                .thenThrow(new IllegalStateException("Invalid payment state transition"));

        mockMvc.perform(post("/api/payments")
                        .header("Idempotency-Key", IDEMPOTENCY_KEY)
                        .principal(auth)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("Conflict"))
                .andExpect(jsonPath("$.message").value("Invalid payment state transition"));
    }

    @Test
    void createPayment_invalidRequest_returns400BadRequest() throws Exception {
        PaymentRequest invalidRequest = new PaymentRequest(
                null,
                new BigDecimal("0.00"),
                null,
                Map.of()
        );

        mockMvc.perform(post("/api/payments")
                        .header("Idempotency-Key", IDEMPOTENCY_KEY)
                        .principal(auth)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(invalidRequest)))
                .andExpect(status().isBadRequest());
    }

    @Test
    void getPayment_existingReference_returns200Ok() throws Exception {
        when(paymentService.getPayment("PAY-12345", EMAIL))
                .thenReturn(sampleResponse);

        mockMvc.perform(get("/api/payments/PAY-12345")
                        .principal(auth))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paymentReference").value("PAY-12345"))
                .andExpect(jsonPath("$.status").value("Completed"));
    }

    @Test
    void getPaymentHistory_returns200OkWithList() throws Exception {
        when(paymentService.getPaymentsByCustomerEmail(EMAIL))
                .thenReturn(List.of(sampleResponse));

        mockMvc.perform(get("/api/payments")
                        .principal(auth))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].paymentReference").value("PAY-12345"))
                .andExpect(jsonPath("$[0].status").value("Completed"));
    }
}