package com.paylink.paylink_backend.wallet;

import java.math.BigDecimal;
import java.util.UUID;

public interface WalletService {

    void holdFunds(Long userId, UUID paymentId, BigDecimal amount);

    void captureFunds(Long userId, UUID paymentId, BigDecimal amount);

    void releaseFunds(Long userId, UUID paymentId, BigDecimal amount);

    void refundFunds(Long userId, UUID paymentId, BigDecimal amount);
}