package com.paylink.paylink_backend.reconciliation;

import com.paylink.paylink_backend.common.exception.DuplicateResourceException;
import com.paylink.paylink_backend.reconciliation.dtos.RunReconciliationRequest;
import com.paylink.paylink_backend.reconciliation.service.ReconciliationScheduler;
import com.paylink.paylink_backend.reconciliation.service.ReconciliationService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;
import tools.jackson.databind.ObjectMapper;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ReconciliationSchedulerTest {

    @Mock
    private ReconciliationService reconciliationService;

    @Mock
    private ObjectMapper objectMapper;

    @InjectMocks
    private ReconciliationScheduler scheduler;

    @TempDir
    Path tempDir;

    @Test
    void runNightlyReconciliation_missingDirectory_skipsGracefully() {
        ReflectionTestUtils.setField(scheduler, "settlementDir", tempDir.resolve("missing").toString());

        scheduler.runNightlyReconciliation();

        verifyNoInteractions(reconciliationService);
    }

    @Test
    void runNightlyReconciliation_validJson_runsAndMovesToProcessed() throws Exception {
        Path file = tempDir.resolve("elec_2026_12_18.json");
        Files.writeString(file, "{}");
        RunReconciliationRequest request = new RunReconciliationRequest(
                1, LocalDate.of(2026, 12, 18), "elec_2026_12_18.json", List.of()
        );
        when(objectMapper.readValue(anyString(), eq(RunReconciliationRequest.class))).thenReturn(request);
        ReflectionTestUtils.setField(scheduler, "settlementDir", tempDir.toString());

        scheduler.runNightlyReconciliation();

        verify(reconciliationService).runReconciliation(request, null);
        assertTrue(Files.exists(tempDir.resolve("processed").resolve("elec_2026_12_18.json")));
    }

    @Test
    void runNightlyReconciliation_duplicateFile_movesToProcessed() throws Exception {
        Path file = tempDir.resolve("dup.json");
        Files.writeString(file, "{}");
        RunReconciliationRequest request = new RunReconciliationRequest(
                1, LocalDate.of(2026, 12, 18), "dup.json", List.of()
        );
        when(objectMapper.readValue(anyString(), eq(RunReconciliationRequest.class))).thenReturn(request);
        when(reconciliationService.runReconciliation(request, null))
                .thenThrow(new DuplicateResourceException("Already processed"));
        ReflectionTestUtils.setField(scheduler, "settlementDir", tempDir.toString());

        scheduler.runNightlyReconciliation();

        assertTrue(Files.exists(tempDir.resolve("processed").resolve("dup.json")));
    }

    @Test
    void runNightlyReconciliation_invalidFile_movesToFailed() throws Exception {
        Path file = tempDir.resolve("bad.json");
        Files.writeString(file, "{invalid}");
        when(objectMapper.readValue(anyString(), eq(RunReconciliationRequest.class)))
                .thenThrow(new RuntimeException("Parse error"));
        ReflectionTestUtils.setField(scheduler, "settlementDir", tempDir.toString());

        scheduler.runNightlyReconciliation();

        assertTrue(Files.exists(tempDir.resolve("failed").resolve("bad.json")));
    }
}