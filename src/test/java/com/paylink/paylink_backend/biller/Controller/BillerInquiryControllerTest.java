package com.paylink.paylink_backend.biller.Controller;

import com.paylink.paylink_backend.biller.controllers.BillInquiryController;
import com.paylink.paylink_backend.biller.dtos.BillInquiryException;
import com.paylink.paylink_backend.biller.dtos.BillInquiryExceptionHandler;
import com.paylink.paylink_backend.biller.dtos.BillInquiryResponse;
import com.paylink.paylink_backend.biller.services.BillInquiryService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.math.BigDecimal;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class BillInquiryControllerTest {

    @Mock
    BillInquiryService billInquiryService;
    @InjectMocks
    BillInquiryController controller;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.standaloneSetup(controller)
                .setControllerAdvice(new BillInquiryExceptionHandler())
                .build();
    }

    @Test
    void validRequest_returns200WithAmounts() throws Exception {
        when(billInquiryService.inquire(any())).thenReturn(new BillInquiryResponse(
                "ELECTROCO", 10, "Ahmed Ali", "1234567890",
                new BigDecimal("150.50"), new BigDecimal("5.00"), new BigDecimal("155.50"),
                "EGP", false));

        mockMvc.perform(post("/api/bills/inquiry")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"billerId":1,"serviceId":10,"inputValues":{"100":"1234567890"}}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.billAmount").value(150.50))
                .andExpect(jsonPath("$.feeAmount").value(5.00))
                .andExpect(jsonPath("$.totalAmount").value(155.50))
                .andExpect(jsonPath("$.promotionApplied").value(false));
    }

    @Test
    void missingBillerId_returns400_andServiceNotCalled() throws Exception {
        mockMvc.perform(post("/api/bills/inquiry")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"serviceId\":10}"))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(billInquiryService);
    }

    @Test
    void negativeAmount_returns400() throws Exception {
        mockMvc.perform(post("/api/bills/inquiry")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"billerId\":1,\"serviceId\":10,\"amount\":-5}"))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(billInquiryService);
    }

    @Test
    void serviceException_isMappedToItsStatusAndMessage() throws Exception {
        when(billInquiryService.inquire(any())).thenThrow(new BillInquiryException(
                HttpStatus.UNPROCESSABLE_ENTITY, "Biller NETCO is batch-only and does not support live bill inquiry"));

        mockMvc.perform(post("/api/bills/inquiry")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"billerId\":4,\"serviceId\":40}"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.status").value(422))
                .andExpect(jsonPath("$.message").value(
                        "Biller NETCO is batch-only and does not support live bill inquiry"));
    }

    @Test
    void billerTimeout_returns504() throws Exception {
        when(billInquiryService.inquire(any())).thenThrow(new BillInquiryException(
                HttpStatus.GATEWAY_TIMEOUT, "Biller did not respond within 10 seconds"));

        mockMvc.perform(post("/api/bills/inquiry")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"billerId\":1,\"serviceId\":10}"))
                .andExpect(status().isGatewayTimeout());
    }
}