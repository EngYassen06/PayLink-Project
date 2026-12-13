package com.paylink.paylink_backend.payment.service;

import com.paylink.paylink_backend.common.entity.OutboxEvent;
import com.paylink.paylink_backend.common.event.PaymentCompletedEvent;
import com.paylink.paylink_backend.common.event.PaymentFailedEvent;
import com.paylink.paylink_backend.payment.repository.OutboxEventRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

import java.time.Instant;

@Service
@RequiredArgsConstructor
public class OutboxEventPublisher {

    private final OutboxEventRepository outboxEventRepository;
    private final ApplicationEventPublisher eventPublisher;
    private final ObjectMapper objectMapper;

    @Transactional
    public void publish(Long eventId) {
        OutboxEvent event = outboxEventRepository.findByIdForUpdate(eventId).orElse(null);
        if (event == null || !"PENDING".equals(event.getStatus())) {
            return;
        }

        Object domainEvent = deserializeEvent(event);
        eventPublisher.publishEvent(domainEvent);

        event.setStatus("PUBLISHED");
        event.setPublishedAt(Instant.now());
        outboxEventRepository.save(event);
    }

    private Object deserializeEvent(OutboxEvent event) {
        return switch (event.getEventType()) {
            case "PAYMENT_COMPLETED" -> objectMapper.readValue(event.getPayload(), PaymentCompletedEvent.class);
            case "PAYMENT_FAILED" -> objectMapper.readValue(event.getPayload(), PaymentFailedEvent.class);
            default -> throw new IllegalArgumentException("Unsupported outbox event type: " + event.getEventType());
        };
    }
}