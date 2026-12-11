package com.paylink.paylink_backend.payment;

import com.paylink.paylink_backend.common.entity.OutboxEvent;
import com.paylink.paylink_backend.payment.repository.OutboxEventRepository;
import com.paylink.paylink_backend.payment.service.OutboxEventPublisher;
import com.paylink.paylink_backend.payment.service.OutboxEventWorker;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class OutboxEventWorkerTest {

    @Mock
    private OutboxEventRepository outboxEventRepository;

    @Mock
    private OutboxEventPublisher outboxEventPublisher;

    @InjectMocks
    private OutboxEventWorker outboxEventWorker;

    @Test
    void publishPendingEvents_whenOneFails_continuesPublishingRemainingEvents() {
        OutboxEvent first = new OutboxEvent();
        first.setId(1L);
        first.setEventType("PAYMENT_COMPLETED");

        OutboxEvent second = new OutboxEvent();
        second.setId(2L);
        second.setEventType("PAYMENT_FAILED");

        when(outboxEventRepository.findTop100ByStatusOrderByCreatedAtAsc("PENDING"))
                .thenReturn(List.of(first, second));
        doThrow(new RuntimeException("Deserialization failed")).when(outboxEventPublisher).publish(1L);

        outboxEventWorker.publishPendingEvents();

        verify(outboxEventPublisher).publish(1L);
        verify(outboxEventPublisher).publish(2L);
    }

    @Test
    void publishPendingEvents_whenNoPendingEvents_doesNothing() {
        when(outboxEventRepository.findTop100ByStatusOrderByCreatedAtAsc("PENDING"))
                .thenReturn(List.of());

        outboxEventWorker.publishPendingEvents();

        verifyNoInteractions(outboxEventPublisher);
    }
}