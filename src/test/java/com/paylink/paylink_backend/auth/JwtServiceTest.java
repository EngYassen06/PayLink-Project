package com.paylink.paylink_backend.auth;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JwtServiceTest {

    private JwtService jwtService;

    @BeforeEach
    void setUp() {
        String secret = "cGF5bGluay1zZWNyZXQta2V5LWZvci1qd3QtdG9rZW4tZ2VuZXJhdGlvbi0yMDI2";
        jwtService = new JwtService(secret, 3600000L);
    }

    @Test
    void shouldGenerateAndValidateToken() {
        String token = jwtService.generateToken("sara@paylink.eg", "CUSTOMER");

        assertEquals("sara@paylink.eg", jwtService.extractEmail(token));
        assertEquals("CUSTOMER", jwtService.extractRole(token));
        assertTrue(jwtService.isTokenValid(token, "sara@paylink.eg"));
    }
}