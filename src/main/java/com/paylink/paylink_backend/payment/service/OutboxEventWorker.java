package com.paylink.paylink_backend.payment.service;

import com.paylink.paylink_backend.payment.repository.OutboxEventRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class OutboxEventWorker {

    private final OutboxEventRepository outboxEventRepository;
    private final OutboxEventPublisher outboxEventPublisher;

    @Scheduled(fixedDelayString = "${payment.outbox.poll-ms:5000}")
    public void publishPendingEvents() {
        // TODO: implement
    }
}