package com.paylink.paylink_backend.wallet;

import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.List;

@Service
public class WalletServiceImpl implements WalletService {

    public WalletServiceImpl(
            com.paylink.paylink_backend.common.repository.WalletRepository walletRepository,
            com.paylink.paylink_backend.common.repository.LedgerEntryRepository ledgerEntryRepository,
            com.paylink.paylink_backend.common.repository.TopUpRepository topUpRepository) {
    }

    @Override
    public void holdFunds(Long userId, Long paymentId, BigDecimal amount) {
        throw new UnsupportedOperationException("Not implemented yet");
    }

    @Override
    public void captureFunds(Long userId, Long paymentId, BigDecimal amount) {
        throw new UnsupportedOperationException("Not implemented yet");
    }

    @Override
    public void releaseFunds(Long userId, Long paymentId, BigDecimal amount) {
        throw new UnsupportedOperationException("Not implemented yet");
    }

    @Override
    public void refundFunds(Long userId, Long paymentId, BigDecimal amount) {
        throw new UnsupportedOperationException("Not implemented yet");
    }

    @Override
    public WalletSummaryResponse getWalletSummary(Integer userId) {
        throw new UnsupportedOperationException("Not implemented yet");
    }

    @Override
    public WalletSummaryResponse topUp(Integer userId, TopUpRequest request) {
        throw new UnsupportedOperationException("Not implemented yet");
    }

    @Override
    public List<LedgerEntryResponse> getLedgerHistory(Integer userId) {
        throw new UnsupportedOperationException("Not implemented yet");
    }
}