package com.paylink.paylink_backend.auth;

import com.paylink.paylink_backend.common.entity.Role;
import com.paylink.paylink_backend.common.entity.User;
import com.paylink.paylink_backend.common.entity.VerificationLevel;
import com.paylink.paylink_backend.common.entity.Wallet;
import com.paylink.paylink_backend.common.exception.DuplicateResourceException;
import com.paylink.paylink_backend.common.exception.InvalidCredentialsException;
import com.paylink.paylink_backend.common.repository.UserRepository;
import com.paylink.paylink_backend.common.repository.WalletRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AuthServiceTest {

    @Mock
    private UserRepository userRepository;

    @Mock
    private WalletRepository walletRepository;

    private PasswordEncoder passwordEncoder;
    private JwtService jwtService;
    private AuthService authService;

    @BeforeEach
    void setUp() {
        passwordEncoder = new BCryptPasswordEncoder();
        String secret = "cGF5bGluay1zZWNyZXQta2V5LWZvci1qd3QtdG9rZW4tZ2VuZXJhdGlvbi0yMDI2";
        jwtService = new JwtService(secret, 3600000L);
        authService = new AuthService(
                userRepository, walletRepository, passwordEncoder, jwtService
        );
    }

    @Test
    void shouldRegisterCustomerWithBasicLevelAndEgpWallet() {
        RegisterRequest request = new RegisterRequest(
                "Sara Ahmed", "Sara@Paylink.eg", "01000000001", "secret123"
        );

        when(userRepository.existsByEmail("sara@paylink.eg")).thenReturn(false);
        when(userRepository.existsByPhone("01000000001")).thenReturn(false);
        when(userRepository.save(any(User.class))).thenAnswer(invocation -> {
            User saved = invocation.getArgument(0);
            saved.setUserId(10);
            return saved;
        });

        AuthResponse response = authService.register(request);

        assertNotNull(response.token());
        assertEquals("sara@paylink.eg", response.email());
        assertEquals("CUSTOMER", response.role());

        ArgumentCaptor<User> userCaptor = ArgumentCaptor.forClass(User.class);
        verify(userRepository).save(userCaptor.capture());
        assertEquals(Role.CUSTOMER, userCaptor.getValue().getRole());
        assertEquals(VerificationLevel.BASIC, userCaptor.getValue().getVerificationLevel());

        ArgumentCaptor<Wallet> walletCaptor = ArgumentCaptor.forClass(Wallet.class);
        verify(walletRepository).save(walletCaptor.capture());
        assertEquals(10, walletCaptor.getValue().getUserId());
        assertEquals("EGP", walletCaptor.getValue().getCurrency());
    }

    @Test
    void shouldRejectDuplicateEmailOnRegister() {
        RegisterRequest request = new RegisterRequest(
                "Sara", "sara@paylink.eg", "01000000001", "secret123"
        );
        when(userRepository.existsByEmail("sara@paylink.eg")).thenReturn(true);

        assertThrows(DuplicateResourceException.class, () -> authService.register(request));
    }

    @Test
    void shouldLoginSuccessfullyWithValidCredentials() {
        User existing = new User();
        existing.setUserId(5);
        existing.setFullName("Ali Hassan");
        existing.setEmail("ali@paylink.eg");
        existing.setPasswordHash(passwordEncoder.encode("pass1234"));
        existing.setRole(Role.AGENT);

        when(userRepository.findByEmail("ali@paylink.eg")).thenReturn(Optional.of(existing));

        AuthResponse response = authService.login(new LoginRequest("ali@paylink.eg", "pass1234"));

        assertNotNull(response.token());
        assertEquals("AGENT", response.role());
    }

    @Test
    void shouldFailLoginWithWrongPassword() {
        User existing = new User();
        existing.setEmail("ali@paylink.eg");
        existing.setPasswordHash(passwordEncoder.encode("pass1234"));
        existing.setRole(Role.AGENT);

        when(userRepository.findByEmail("ali@paylink.eg")).thenReturn(Optional.of(existing));

        assertThrows(
                InvalidCredentialsException.class,
                () -> authService.login(new LoginRequest("ali@paylink.eg", "wrongpass"))
        );
    }
}