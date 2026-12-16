package com.paylink.paylink_backend.payment;

import com.paylink.paylink_backend.common.RabbitMqConfig;
import com.paylink.paylink_backend.common.entity.OutboxEvent;
import com.paylink.paylink_backend.common.event.PaymentCompletedEvent;
import com.paylink.paylink_backend.common.event.PaymentFailedEvent;
import com.paylink.paylink_backend.payment.repository.OutboxEventRepository;
import com.paylink.paylink_backend.payment.service.OutboxEventPublisher;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.amqp.AmqpException;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class OutboxEventPublisherTest {

    @Mock
    private OutboxEventRepository outboxEventRepository;

    @Mock
    private RabbitTemplate rabbitTemplate;

    private ObjectMapper objectMapper;
    private OutboxEventPublisher outboxEventPublisher;

    @BeforeEach
    void setUp() {
        objectMapper = JsonMapper.builder().build();
        outboxEventPublisher = new OutboxEventPublisher(outboxEventRepository, rabbitTemplate, objectMapper);
    }

    @Test
    void publish_whenPendingCompletedEvent_publishesToRabbitMqAndMarksPublished() {
        PaymentCompletedEvent payload = new PaymentCompletedEvent(
                1L,
                100L,
                "ELECTROCO",
                new BigDecimal("100.00"),
                new BigDecimal("5.00"),
                "B-REF-1",
                Instant.now(),
                null,
                null
        );
        OutboxEvent row = buildEvent(10L, "PAYMENT_COMPLETED", "PENDING", objectMapper.writeValueAsString(payload));
        when(outboxEventRepository.findByIdForUpdate(10L)).thenReturn(Optional.of(row));

        outboxEventPublisher.publish(10L);

        verify(rabbitTemplate).convertAndSend(
                RabbitMqConfig.PAYLINK_EVENTS_EXCHANGE,
                RabbitMqConfig.PAYMENT_COMPLETED_ROUTING_KEY,
                payload
        );
        assertEquals("PUBLISHED", row.getStatus());
        assertNotNull(row.getPublishedAt());
        verify(outboxEventRepository).save(row);
    }

    @Test
    void publish_whenPendingFailedEvent_publishesToRabbitMqAndMarksPublished() {
        PaymentFailedEvent payload = new PaymentFailedEvent(
                2L, 101L, "ELECTROCO", new BigDecimal("50.00"), "BILLER_REFUSED", Instant.now()
        );
        OutboxEvent row = buildEvent(11L, "PAYMENT_FAILED", "PENDING", objectMapper.writeValueAsString(payload));
        when(outboxEventRepository.findByIdForUpdate(11L)).thenReturn(Optional.of(row));

        outboxEventPublisher.publish(11L);

        verify(rabbitTemplate).convertAndSend(
                RabbitMqConfig.PAYLINK_EVENTS_EXCHANGE,
                RabbitMqConfig.PAYMENT_FAILED_ROUTING_KEY,
                payload
        );
        assertEquals("PUBLISHED", row.getStatus());
        assertNotNull(row.getPublishedAt());
        verify(outboxEventRepository).save(row);
    }

    @Test
    void publish_whenAlreadyPublished_doesNothing() {
        OutboxEvent row = buildEvent(12L, "PAYMENT_COMPLETED", "PUBLISHED", "{}");
        when(outboxEventRepository.findByIdForUpdate(12L)).thenReturn(Optional.of(row));

        outboxEventPublisher.publish(12L);

        verifyNoInteractions(rabbitTemplate);
        verify(outboxEventRepository, never()).save(any());
    }

    @Test
    void publish_whenEventTypeUnsupported_throwsAndLeavesPending() {
        OutboxEvent row = buildEvent(13L, "UNKNOWN_EVENT", "PENDING", "{}");
        when(outboxEventRepository.findByIdForUpdate(13L)).thenReturn(Optional.of(row));

        assertThrows(IllegalArgumentException.class, () -> outboxEventPublisher.publish(13L));

        assertEquals("PENDING", row.getStatus());
        assertNull(row.getPublishedAt());
        verifyNoInteractions(rabbitTemplate);
        verify(outboxEventRepository, never()).save(any());
    }

    @Test
    void publish_whenBrokerThrows_propagatesAndLeavesPending() {
        PaymentFailedEvent payload = new PaymentFailedEvent(
                4L, 103L, "ELECTROCO", new BigDecimal("75.00"), "TIMEOUT", Instant.now()
        );
        OutboxEvent row = buildEvent(14L, "PAYMENT_FAILED", "PENDING", objectMapper.writeValueAsString(payload));
        when(outboxEventRepository.findByIdForUpdate(14L)).thenReturn(Optional.of(row));
        doThrow(new AmqpException("Broker unavailable"))
                .when(rabbitTemplate)
                .convertAndSend(
                        RabbitMqConfig.PAYLINK_EVENTS_EXCHANGE,
                        RabbitMqConfig.PAYMENT_FAILED_ROUTING_KEY,
                        payload
                );

        assertThrows(AmqpException.class, () -> outboxEventPublisher.publish(14L));

        assertEquals("PENDING", row.getStatus());
        assertNull(row.getPublishedAt());
        verify(outboxEventRepository, never()).save(any());
    }

    private OutboxEvent buildEvent(Long id, String eventType, String status, String payload) {
        OutboxEvent event = new OutboxEvent();
        event.setId(id);
        event.setEventType(eventType);
        event.setStatus(status);
        event.setPayload(payload);
        event.setCreatedAt(Instant.now());
        return event;
    }
}