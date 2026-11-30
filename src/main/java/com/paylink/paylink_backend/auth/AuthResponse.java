package com.paylink.paylink_backend.auth;

public record AuthResponse(
        String token,
        String email,
        String fullName,
        String role
) {
}