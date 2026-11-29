package com.paylink.paylink_backend.auth;

public interface UserAccountService {
    String getUserTier(Long userId); // BASIC or VERIFIED
    boolean isSuspended(Long userId);
    void suspendUser(Long userId, int minutes);
}