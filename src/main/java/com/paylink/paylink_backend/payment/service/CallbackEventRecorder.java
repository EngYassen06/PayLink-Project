package com.paylink.paylink_backend.payment.service;

import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Component
@RequiredArgsConstructor
public class CallbackEventRecorder {

    private static final String INSERT_SQL = """
            INSERT INTO callback_event (biller_id, event_key, key_source)
            VALUES (?, ?, ?)
            """;

    private final JdbcTemplate jdbcTemplate;

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean recordIfAbsent(Integer billerId, String eventKey, String keySource) {
        try {
            jdbcTemplate.update(INSERT_SQL, billerId, eventKey, keySource);
            return true;
        } catch (DuplicateKeyException ex) {
            return false;
        }
    }
}
