package com.paylink.paylink_backend.payment;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.paylink.paylink_backend.common.entity.OutboxEvent;
import com.paylink.paylink_backend.common.event.PaymentCompletedEvent;
import com.paylink.paylink_backend.payment.repository.OutboxEventRepository;
import com.paylink.paylink_backend.wallet.WalletService;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.List;

@Component
public class CommissionOutboxProcessor {

    private static final Logger log =
            LoggerFactory.getLogger(CommissionOutboxProcessor.class);

    private final OutboxEventRepository outboxEventRepository;
    private final WalletService walletService;
    private final ObjectMapper objectMapper;

    public CommissionOutboxProcessor(
            OutboxEventRepository outboxEventRepository,
            WalletService walletService,
            ObjectMapper objectMapper) {
        this.outboxEventRepository = outboxEventRepository;
        this.walletService = walletService;
        this.objectMapper = objectMapper;
    }

    @Scheduled(fixedDelay = 5000)
    public void processPendingCommissionEvents() {

        List<OutboxEvent> events =
                outboxEventRepository.findByEventTypeAndStatus(
                        "PAYMENT_COMPLETED", "PENDING");

        for (OutboxEvent event : events) {
            try {
                PaymentCompletedEvent payload =
                        objectMapper.readValue(
                                event.getPayload(),
                                PaymentCompletedEvent.class);

                if (payload.agentId() != null
                        && payload.commissionAmount() != null
                        && payload.commissionAmount()
                        .compareTo(BigDecimal.ZERO) > 0) {

                    walletService.creditCommission(
                            payload.agentId(),
                            payload.commissionAmount(),
                            event.getPayment().getPaymentReference());
                }

                event.setStatus("PROCESSED");
                outboxEventRepository.save(event);

            } catch (Exception ex) {
                log.error(
                        "Failed to process commission for outbox event {}",
                        event.getId(),
                        ex);
            }
        }
    }
}