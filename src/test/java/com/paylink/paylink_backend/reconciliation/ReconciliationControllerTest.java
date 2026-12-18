package com.paylink.paylink_backend.reconciliation;

import com.paylink.paylink_backend.auth.JwtService;
import com.paylink.paylink_backend.auth.SecurityConfig;
import com.paylink.paylink_backend.common.entity.User;
import com.paylink.paylink_backend.common.exception.DuplicateResourceException;
import com.paylink.paylink_backend.common.exception.GlobalExceptionHandler;
import com.paylink.paylink_backend.common.repository.UserRepository;
import com.paylink.paylink_backend.reconciliation.controller.ReconciliationController;
import com.paylink.paylink_backend.reconciliation.dtos.ReconciliationReportResponse;
import com.paylink.paylink_backend.reconciliation.dtos.RunReconciliationRequest;
import com.paylink.paylink_backend.reconciliation.dtos.SettlementRecordItemRequest;
import com.paylink.paylink_backend.reconciliation.service.ReconciliationService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(ReconciliationController.class)
@Import({SecurityConfig.class, GlobalExceptionHandler.class})
class ReconciliationControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private ReconciliationService reconciliationService;

    @MockitoBean
    private UserRepository userRepository;

    @MockitoBean
    private JwtService jwtService;

    private final ObjectMapper objectMapper = new ObjectMapper();

    @BeforeEach
    void setUp() {
        User admin = new User();
        admin.setUserId(99);
        admin.setEmail("admin@paylink.com");
        when(userRepository.findByEmail("admin@paylink.com")).thenReturn(Optional.of(admin));
    }

    @Test
    void getReports_asSupport_returns200Ok() throws Exception {
        when(reconciliationService.getReports(null, null)).thenReturn(List.of());

        mockMvc.perform(get("/api/reconciliation/reports")
                        .with(user("support@paylink.com").roles("SUPPORT")))
                .andExpect(status().isOk());
    }

    @Test
    void runReconciliation_asAdmin_returns201Created() throws Exception {
        RunReconciliationRequest request = new RunReconciliationRequest(
                1,
                LocalDate.of(2026, 12, 8),
                "elec_dec08.csv",
                List.of(new SettlementRecordItemRequest("PAY-100", new BigDecimal("200.00"), "COMPLETED"))
        );

        ReconciliationReportResponse response = new ReconciliationReportResponse(
                10,
                1,
                "ELEC_CAIRO",
                LocalDate.of(2026, 12, 8),
                "elec_dec08.csv",
                "MATCHED",
                Instant.parse("2026-12-08T12:00:00Z"),
                1,
                1,
                0,
                List.of()
        );

        when(reconciliationService.runReconciliation(any(RunReconciliationRequest.class), eq(99L)))
                .thenReturn(response);

        mockMvc.perform(post("/api/reconciliation/run")
                        .with(user("admin@paylink.com").roles("ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.settlementFileId").value(10))
                .andExpect(jsonPath("$.status").value("MATCHED"));
    }

    @Test
    void runReconciliation_duplicateFile_returns409Conflict() throws Exception {
        RunReconciliationRequest request = new RunReconciliationRequest(
                1,
                LocalDate.of(2026, 12, 8),
                "dup.csv",
                List.of()
        );

        when(reconciliationService.runReconciliation(any(RunReconciliationRequest.class), eq(99L)))
                .thenThrow(new DuplicateResourceException("Duplicate settlement file"));

        mockMvc.perform(post("/api/reconciliation/run")
                        .with(user("admin@paylink.com").roles("ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isConflict());
    }

    @Test
    void runReconciliation_asCustomer_returns403Forbidden() throws Exception {
        RunReconciliationRequest request = new RunReconciliationRequest(
                1,
                LocalDate.of(2026, 12, 8),
                "elec.csv",
                List.of()
        );

        mockMvc.perform(post("/api/reconciliation/run")
                        .with(user("customer@paylink.com").roles("CUSTOMER"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isForbidden());
    }

    @Test
    void getReports_asAdmin_returns200Ok() throws Exception {
        when(reconciliationService.getReports(null, null)).thenReturn(List.of());

        mockMvc.perform(get("/api/reconciliation/reports")
                        .with(user("admin@paylink.com").roles("ADMIN")))
                .andExpect(status().isOk());
    }

    @Test
    void getReports_unauthenticated_returns403Forbidden() throws Exception {
        mockMvc.perform(get("/api/reconciliation/reports"))
                .andExpect(status().isForbidden());
    }
}