package com.paylink.paylink_backend.reconciliation.service;

import com.paylink.paylink_backend.common.exception.DuplicateResourceException;
import com.paylink.paylink_backend.reconciliation.dtos.RunReconciliationRequest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

@Slf4j
@Component
@RequiredArgsConstructor
public class ReconciliationScheduler {

    private final ReconciliationService reconciliationService;
    private final ObjectMapper objectMapper;

    @Value("${reconciliation.settlement-dir:./settlements}")
    private String settlementDir;

    @Scheduled(cron = "${reconciliation.cron:0 0 2 * * *}", zone = "UTC")
    public void runNightlyReconciliation() {
        Path dir = Path.of(settlementDir);
        if (!Files.isDirectory(dir)) {
            log.debug("Settlement directory '{}' does not exist; skipping nightly reconciliation.", dir);
            return;
        }

        List<Path> jsonFiles;
        try (Stream<Path> stream = Files.list(dir)) {
            jsonFiles = stream
                    .filter(Files::isRegularFile)
                    .filter(p -> p.getFileName().toString().toLowerCase().endsWith(".json"))
                    .sorted(Comparator.comparing(p -> p.getFileName().toString()))
                    .toList();
        } catch (IOException ex) {
            log.error("Failed to list settlement files in '{}'", dir, ex);
            return;
        }

        for (Path file : jsonFiles) {
            processSettlementFile(dir, file);
        }
    }

    private void processSettlementFile(Path baseDir, Path file) {
        try {
            String json = Files.readString(file, StandardCharsets.UTF_8);
            RunReconciliationRequest request = objectMapper.readValue(json, RunReconciliationRequest.class);
            reconciliationService.runReconciliation(request, null);
            moveFile(file, baseDir.resolve("processed"));
            log.info("Nightly reconciliation completed for file '{}'", file.getFileName());
        } catch (DuplicateResourceException ex) {
            log.warn("Skipping already processed settlement file '{}': {}", file.getFileName(), ex.getMessage());
            moveFile(file, baseDir.resolve("processed"));
        } catch (Exception ex) {
            log.error("Nightly reconciliation failed for file '{}'", file.getFileName(), ex);
            moveFile(file, baseDir.resolve("failed"));
        }
    }

    private void moveFile(Path source, Path targetDir) {
        try {
            Files.createDirectories(targetDir);
            Files.move(source, targetDir.resolve(source.getFileName()), StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException ex) {
            log.error("Failed to move settlement file '{}' to '{}'", source, targetDir, ex);
        }
    }
}