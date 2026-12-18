package com.paylink.paylink_backend.payment.repository;

import com.paylink.paylink_backend.common.entity.CallbackEvent;
import com.paylink.paylink_backend.common.entity.CallbackEventId;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface CallbackEventRepository extends JpaRepository<CallbackEvent, CallbackEventId> {
}
