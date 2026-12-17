package com.paylink.paylink_backend.fee;

import com.paylink.paylink_backend.audit.AuditService;
import com.paylink.paylink_backend.common.entity.Biller;
import com.paylink.paylink_backend.common.entity.Promotion;
import com.paylink.paylink_backend.common.entity.User;
import com.paylink.paylink_backend.common.repository.BillerRepository;
import com.paylink.paylink_backend.common.repository.PromotionRepository;
import com.paylink.paylink_backend.common.repository.UserRepository;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;

@RestController
@RequestMapping("/api/admin/promotions")
public class PromotionAdminController {

    private final PromotionRepository promotionRepository;
    private final BillerRepository billerRepository;
    private final UserRepository userRepository;
    private final AuditService auditService;

    public PromotionAdminController(
            PromotionRepository promotionRepository,
            BillerRepository billerRepository,
            UserRepository userRepository,
            AuditService auditService) {
        this.promotionRepository = promotionRepository;
        this.billerRepository = billerRepository;
        this.userRepository = userRepository;
        this.auditService = auditService;
    }

    @PostMapping
    @PreAuthorize("hasRole('ADMIN')")
    @Transactional
    public Promotion createPromotion(@Valid @RequestBody PromotionCreateRequest request) {
        Long actorUserId = resolveActorUserId();

        if (request.billerId() == null) {
            throw new IllegalArgumentException("Biller ID is required");
        }

        if (request.name() == null || request.name().isBlank()) {
            throw new IllegalArgumentException("Promotion name is required");
        }

        if (request.startsAt() == null || request.endsAt() == null) {
            throw new IllegalArgumentException("Promotion dates are required");
        }

        if (!request.endsAt().isAfter(request.startsAt())) {
            throw new IllegalArgumentException("End date must be after start date");
        }

        Biller biller = billerRepository.findById(request.billerId())
                .orElseThrow(() -> new IllegalArgumentException("Biller not found"));

        Promotion promotion = new Promotion();
        promotion.setBiller(biller);
        promotion.setName(request.name());
        promotion.setStartsAt(request.startsAt());
        promotion.setEndsAt(request.endsAt());
        promotion.setIsEnabled(
                request.isEnabled() != null ? request.isEnabled() : false
        );
        promotion.setCreatedAt(Instant.now());

        Promotion saved = promotionRepository.save(promotion);

        String entityId = saved.getId() != null ? String.valueOf(saved.getId()) : saved.getName();
        String auditReason = (request.reason() != null && !request.reason().isBlank())
                ? request.reason().trim()
                : "Created promotion '" + saved.getName() + "' for biller " + biller.getCode();
        String newValue = "biller=" + biller.getCode()
                + ", name=" + saved.getName()
                + ", enabled=" + saved.getIsEnabled()
                + ", startsAt=" + saved.getStartsAt()
                + ", endsAt=" + saved.getEndsAt();

        auditService.log(
                actorUserId,
                "PROMOTION_CREATED",
                "PROMOTION",
                entityId,
                auditReason,
                null,
                newValue
        );

        return saved;
    }

    private Long resolveActorUserId() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || authentication.getName() == null
                || authentication.getName().isBlank()) {
            throw new ResponseStatusException(
                    HttpStatus.UNAUTHORIZED, "Authenticated admin user not found");
        }
        return userRepository.findByEmail(authentication.getName())
                .map(User::getUserId)
                .map(Integer::longValue)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.UNAUTHORIZED, "Authenticated admin user not found"));
    }
}