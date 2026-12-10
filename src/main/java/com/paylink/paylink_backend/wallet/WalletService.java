    package com.paylink.paylink_backend.wallet;

    import java.math.BigDecimal;
    import java.util.List;

    public interface WalletService {

        void holdFunds(Long userId, BigDecimal amount, String paymentRef);

        void captureHold(String paymentRef);

        void releaseHold(String paymentRef);

        void creditCommission(Long agentId, BigDecimal amount, String paymentRef);

        void refundFunds(Long userId, Long paymentId, BigDecimal amount);

        WalletSummaryResponse getWalletSummary(Integer userId);

        WalletSummaryResponse topUp(Integer userId, TopUpRequest request);

        WalletSummaryResponse agentCashTopUp(
                Integer agentUserId, Integer customerUserId, BigDecimal amount);

        List<LedgerEntryResponse> getLedgerHistory(Integer userId);
    }