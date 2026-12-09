package com.paylink.paylink_backend.fee;

import org.springframework.stereotype.Service;

import java.math.BigDecimal;

@Service
public class MockFeeService implements FeeService {

    @Override
    public FeeBreakdown calculateFee(String billerCode, BigDecimal amount) {
        return new FeeBreakdown(amount, BigDecimal.ZERO, amount);
    }
}