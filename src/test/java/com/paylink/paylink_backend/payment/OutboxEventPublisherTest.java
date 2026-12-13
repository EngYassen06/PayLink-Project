package com.paylink.paylink_backend.payment;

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
import org.springframework.context.ApplicationEventPublisher;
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
    private ApplicationEventPublisher eventPublisher;

    private ObjectMapper objectMapper;
    private OutboxEventPublisher outboxEventPublisher;

    @BeforeEach
    void setUp() {
        objectMapper = JsonMapper.builder().build();
        outboxEventPublisher = new OutboxEventPublisher(outboxEventRepository, eventPublisher, objectMapper);
    }

    @Test
    void publish_whenPendingCompletedEvent_publishesAndMarksPublished() {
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

        verify(eventPublisher).publishEvent(payload);
        assertEquals("PUBLISHED", row.getStatus());
        assertNotNull(row.getPublishedAt());
        verify(outboxEventRepository).save(row);
    }

    @Test
    void publish_whenPendingFailedEvent_publishesAndMarksPublished() {
        PaymentFailedEvent payload = new PaymentFailedEvent(
                2L, 101L, "ELECTROCO", new BigDecimal("50.00"), "BILLER_REFUSED", Instant.now()
        );
        OutboxEvent row = buildEvent(11L, "PAYMENT_FAILED", "PENDING", objectMapper.writeValueAsString(payload));
        when(outboxEventRepository.findByIdForUpdate(11L)).thenReturn(Optional.of(row));

        outboxEventPublisher.publish(11L);

        verify(eventPublisher).publishEvent(payload);
        assertEquals("PUBLISHED", row.getStatus());
        assertNotNull(row.getPublishedAt());
        verify(outboxEventRepository).save(row);
    }

    @Test
    void publish_whenAlreadyPublished_doesNothing() {
        OutboxEvent row = buildEvent(12L, "PAYMENT_COMPLETED", "PUBLISHED", "{}");
        when(outboxEventRepository.findByIdForUpdate(12L)).thenReturn(Optional.of(row));

        outboxEventPublisher.publish(12L);

        verifyNoInteractions(eventPublisher);
        verify(outboxEventRepository, never()).save(any());
    }

    @Test
    void publish_whenEventTypeUnsupported_throwsAndLeavesPending() {
        OutboxEvent row = buildEvent(13L, "UNKNOWN_EVENT", "PENDING", "{}");
        when(outboxEventRepository.findByIdForUpdate(13L)).thenReturn(Optional.of(row));

        assertThrows(IllegalArgumentException.class, () -> outboxEventPublisher.publish(13L));

        assertEquals("PENDING", row.getStatus());
        assertNull(row.getPublishedAt());
        verifyNoInteractions(eventPublisher);
        verify(outboxEventRepository, never()).save(any());
    }

    @Test
    void publish_whenListenerThrows_propagatesAndLeavesPending() {
        PaymentFailedEvent payload = new PaymentFailedEvent(
                4L, 103L, "ELECTROCO", new BigDecimal("75.00"), "TIMEOUT", Instant.now()
        );
        OutboxEvent row = buildEvent(14L, "PAYMENT_FAILED", "PENDING", objectMapper.writeValueAsString(payload));
        when(outboxEventRepository.findByIdForUpdate(14L)).thenReturn(Optional.of(row));
        doThrow(new RuntimeException("Notification listener failed")).when(eventPublisher).publishEvent(any());

        assertThrows(RuntimeException.class, () -> outboxEventPublisher.publish(14L));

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