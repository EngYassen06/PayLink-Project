package com.paylink.paylink_backend.support;

import com.paylink.paylink_backend.audit.AuditService;
import com.paylink.paylink_backend.common.entity.Role;
import com.paylink.paylink_backend.common.entity.User;
import com.paylink.paylink_backend.common.entity.VerificationLevel;
import com.paylink.paylink_backend.common.repository.UserRepository;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import com.paylink.paylink_backend.common.exception.DuplicateResourceException;
import com.paylink.paylink_backend.common.exception.ResourceNotFoundException;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class KycServiceTest {

    @Mock
    private UserRepository userRepository;

    @Mock
    private AuditService auditService;

    @InjectMocks
    private KycService kycService;

    // Test 1: Successfully verify a BASIC customer.
    @Test
    void verifyCustomerSuccessfully() {

        Integer userId = 10;
        Integer actorId = 20;

        User user = new User();
        user.setUserId(userId);
        user.setRole(Role.CUSTOMER);
        user.setVerificationLevel(VerificationLevel.BASIC);

        when(userRepository.findById(userId))
                .thenReturn(Optional.of(user));

        kycService.verifyUser(userId, actorId);

        assertEquals(
                VerificationLevel.VERIFIED,
                user.getVerificationLevel()
        );

        verify(userRepository).save(user);

        verify(auditService).log(
                20L,
                "VERIFY_USER",
                "USER",
                "10",
                "Customer verification level changed from BASIC to VERIFIED"
        );
    }

    // Test 2: Reject verifying an already VERIFIED customer.
    @Test
    void rejectAlreadyVerifiedCustomer() {

        User user = new User();
        user.setRole(Role.CUSTOMER);
        user.setVerificationLevel(VerificationLevel.VERIFIED);

        when(userRepository.findById(10))
                .thenReturn(Optional.of(user));

        assertThrows(
                DuplicateResourceException.class,
                () -> kycService.verifyUser(10, 20)
        );

        verify(userRepository, never()).save(any());
        verify(auditService, never()).log(
                any(), anyString(), anyString(), anyString(), anyString()
        );
    }

    // Test 3: Reject verifying a nonexistent user.
    @Test
    void rejectNonexistentUser() {

        when(userRepository.findById(10))
                .thenReturn(Optional.empty());

        assertThrows(
                ResourceNotFoundException.class,
                () -> kycService.verifyUser(10, 20)
        );

        verify(userRepository, never()).save(any());
        verify(auditService, never()).log(
                any(), anyString(), anyString(), anyString(), anyString()
        );
    }

    // Test 4: Reject verifying an AGENT.
    @Test
    void rejectVerifyingAgent() {

        User user = new User();
        user.setRole(Role.AGENT);
        user.setVerificationLevel(VerificationLevel.BASIC);

        when(userRepository.findById(10))
                .thenReturn(Optional.of(user));

        assertThrows(
                IllegalArgumentException.class,
                () -> kycService.verifyUser(10, 20)
        );

        verify(userRepository, never()).save(any());
        verify(auditService, never()).log(
                any(), anyString(), anyString(), anyString(), anyString()
        );
    }

    // Test 5: Reject verifying a SUPPORT employee.
    @Test
    void rejectVerifyingSupportEmployee() {

        User user = new User();
        user.setRole(Role.SUPPORT);
        user.setVerificationLevel(VerificationLevel.BASIC);

        when(userRepository.findById(10))
                .thenReturn(Optional.of(user));

        assertThrows(
                IllegalArgumentException.class,
                () -> kycService.verifyUser(10, 20)
        );

        verify(userRepository, never()).save(any());
        verify(auditService, never()).log(
                any(), anyString(), anyString(), anyString(), anyString()
        );
    }

    // Test 6: Reject verifying an ADMIN.
    @Test
    void rejectVerifyingAdmin() {

        User user = new User();
        user.setRole(Role.ADMIN);
        user.setVerificationLevel(VerificationLevel.BASIC);

        when(userRepository.findById(10))
                .thenReturn(Optional.of(user));

        assertThrows(
                IllegalArgumentException.class,
                () -> kycService.verifyUser(10, 20)
        );

        verify(userRepository, never()).save(any());
        verify(auditService, never()).log(
                any(), anyString(), anyString(), anyString(), anyString()
        );
    }
}