package com.paylink.paylink_backend.wallet;

import java.math.BigDecimal;
import java.util.UUID;

public interface WalletService {

    void holdFunds(Long userId, Long paymentId, BigDecimal amount);

    void captureFunds(Long userId, Long paymentId, BigDecimal amount);

    void releaseFunds(Long userId, Long paymentId, BigDecimal amount);

    void refundFunds(Long userId, Long paymentId, BigDecimal amount);
}