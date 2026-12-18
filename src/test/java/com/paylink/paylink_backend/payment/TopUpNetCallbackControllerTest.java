package com.paylink.paylink_backend.payment;

import com.paylink.paylink_backend.auth.JwtService;
import com.paylink.paylink_backend.payment.controller.TopUpNetCallbackController;
import com.paylink.paylink_backend.payment.dtos.TopUpNetCallbackRequest;
import com.paylink.paylink_backend.payment.dtos.TopUpNetCallbackResponse;
import com.paylink.paylink_backend.payment.service.TopUpNetCallbackService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.util.HexFormat;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(
        controllers = TopUpNetCallbackController.class,
        properties = "biller.topupnet.callback-secret=test-callback-secret"
)
@AutoConfigureMockMvc(addFilters = false)
class TopUpNetCallbackControllerTest {

    private static final String CALLBACK_BODY = """
            {"paymentRef":"PAY-TOPUP-1","phoneNumber":"01012345678",
             "operator":"VODAFONE","amount":50.00,"currency":"EGP",
             "status":"success","failureReason":null,
             "completedAt":"2026-12-18T00:00:00Z"}
            """;

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private TopUpNetCallbackService callbackService;

    @MockitoBean
    private JwtService jwtService;

    @Test
    void missingSignatureReturnsUnauthorizedWithoutProcessingCallback() throws Exception {
        mockMvc.perform(post("/api/callbacks/topupnet")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(CALLBACK_BODY))
                .andExpect(status().isUnauthorized());

        verifyNoInteractions(callbackService);
    }

    @Test
    void invalidSignatureReturnsUnauthorizedWithoutProcessingCallback() throws Exception {
        mockMvc.perform(post("/api/callbacks/topupnet")
                        .header("X-Callback-Signature", "00".repeat(32))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(CALLBACK_BODY))
                .andExpect(status().isUnauthorized());

        verifyNoInteractions(callbackService);
    }

    @Test
    void validSignatureProcessesCallback() throws Exception {
        byte[] body = CALLBACK_BODY.getBytes(StandardCharsets.UTF_8);
        when(callbackService.handleCallback(any(TopUpNetCallbackRequest.class)))
                .thenReturn(new TopUpNetCallbackResponse(
                        "PAY-TOPUP-1", "Completed", false, "Callback processed"));

        mockMvc.perform(post("/api/callbacks/topupnet")
                        .header("X-Callback-Signature", sign(body))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paymentReference").value("PAY-TOPUP-1"))
                .andExpect(jsonPath("$.status").value("Completed"))
                .andExpect(jsonPath("$.duplicate").value(false));

        verify(callbackService).handleCallback(any(TopUpNetCallbackRequest.class));
    }

    private String sign(byte[] body) throws Exception {
        Mac hmac = Mac.getInstance("HmacSHA256");
        hmac.init(new SecretKeySpec(
                "test-callback-secret".getBytes(StandardCharsets.UTF_8),
                "HmacSHA256"
        ));
        return HexFormat.of().formatHex(hmac.doFinal(body));
    }
}
