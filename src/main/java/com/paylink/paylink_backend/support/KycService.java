package com.paylink.paylink_backend.support;

import com.paylink.paylink_backend.audit.AuditService;
import com.paylink.paylink_backend.common.entity.Role;
import com.paylink.paylink_backend.common.entity.User;
import com.paylink.paylink_backend.common.entity.VerificationLevel;
import com.paylink.paylink_backend.common.repository.UserRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.paylink.paylink_backend.common.exception.DuplicateResourceException;
import com.paylink.paylink_backend.common.exception.ResourceNotFoundException;
@Service
public class KycService {

    private final UserRepository userRepository;
    private final AuditService auditService;

    public KycService(
            UserRepository userRepository,
            AuditService auditService) {
        this.userRepository = userRepository;
        this.auditService = auditService;
    }

    @Transactional
    public void verifyUser(Integer userId, Integer actorId) {

        // Check that the target user exists.
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));

        // Check that the target is a customer.
        if (user.getRole() != Role.CUSTOMER) {
            throw new IllegalArgumentException(
                    "Only customers can be verified");
        }

        // Check that the customer is currently BASIC.
        if (user.getVerificationLevel() != VerificationLevel.BASIC) {
            throw new DuplicateResourceException(
                    "Customer is already verified or has an invalid verification level");
        }

        // Promote the customer to VERIFIED.
        user.setVerificationLevel(VerificationLevel.VERIFIED);
        userRepository.save(user);

        // Record the action.
        auditService.log(
                actorId.longValue(),
                "VERIFY_USER",
                "USER",
                userId.toString(),
                "Customer verification level changed from BASIC to VERIFIED"
        );
    }
}