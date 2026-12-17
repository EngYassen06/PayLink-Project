package com.paylink.paylink_backend.payment.repository;

import com.paylink.paylink_backend.common.entity.CallbackEvent;
import com.paylink.paylink_backend.common.entity.CallbackEventId;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

@Repository
public interface CallbackEventRepository extends JpaRepository<CallbackEvent, CallbackEventId> {

    @Modifying
    @Query(value = """
            INSERT IGNORE INTO callback_event (biller_id, event_key, key_source)
            VALUES (:billerId, :eventKey, :keySource)
            """, nativeQuery = true)
    int insertIfAbsent(
            @Param("billerId") Integer billerId,
            @Param("eventKey") String eventKey,
            @Param("keySource") String keySource
    );
}