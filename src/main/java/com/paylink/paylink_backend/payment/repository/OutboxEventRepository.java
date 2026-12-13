package com.paylink.paylink_backend.payment.repository;

import com.paylink.paylink_backend.common.entity.OutboxEvent;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;
import org.springframework.data.jpa.repository.EntityGraph;

import java.util.List;

@Repository
public interface OutboxEventRepository extends JpaRepository<OutboxEvent, Long> {

    @EntityGraph(attributePaths = "payment")
    List<OutboxEvent> findByEventTypeAndStatus(
            String eventType,
            String status
    );
}