package com.paylink.paylink_backend.wallet;

import java.math.BigDecimal;
import java.util.List;

public interface WalletService {

    void holdFunds(Long userId, Long paymentId, BigDecimal amount);

    void captureFunds(Long userId, Long paymentId, BigDecimal amount);

    void releaseFunds(Long userId, Long paymentId, BigDecimal amount);

    void refundFunds(Long userId, Long paymentId, BigDecimal amount);

    WalletSummaryResponse getWalletSummary(Integer userId);

    WalletSummaryResponse topUp(Integer userId, TopUpRequest request);

    WalletSummaryResponse topUp(Integer userId, boolean isAgent, TopUpRequest request);

    List<LedgerEntryResponse> getLedgerHistory(Integer userId);
}