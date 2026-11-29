package com.paylink.paylink_backend.fee;

import java.math.BigDecimal;

public interface FeeService {

    FeeBreakdown calculateFee(String billerCode, BigDecimal amount);
}