package com.paylink.paylink_backend.wallet;

import com.paylink.paylink_backend.common.exception.ResourceNotFoundException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
public class JdbcPaymentReferenceResolver implements PaymentReferenceResolver {

    private final JdbcTemplate jdbcTemplate;

    public JdbcPaymentReferenceResolver(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public PaymentRefInfo resolveByReference(String paymentRef) {
        List<PaymentRefInfo> results = jdbcTemplate.query(
                "SELECT payment_id, customer_id, wallet_id, fee_amount FROM payment "
                        + "WHERE payment_reference = ?",
                (rs, rowNum) -> new PaymentRefInfo(
                        rs.getLong("payment_id"),
                        rs.getInt("customer_id"),
                        rs.getInt("wallet_id"),
                        rs.getBigDecimal("fee_amount")
                ),
                paymentRef
        );
        if (results.isEmpty()) {
            throw new ResourceNotFoundException(
                    "Payment not found for reference: " + paymentRef
            );
        }
        return results.get(0);
    }
}