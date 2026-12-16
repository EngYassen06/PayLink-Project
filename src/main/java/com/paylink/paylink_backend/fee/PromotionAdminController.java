package com.paylink.paylink_backend.fee;

import com.paylink.paylink_backend.common.entity.Biller;
import com.paylink.paylink_backend.common.entity.Promotion;
import com.paylink.paylink_backend.common.repository.BillerRepository;
import com.paylink.paylink_backend.common.repository.PromotionRepository;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import java.time.Instant;


@RestController
@RequestMapping("/api/admin/promotions")
public class PromotionAdminController {

    private final PromotionRepository promotionRepository;
    private final BillerRepository billerRepository;

    public PromotionAdminController(
            PromotionRepository promotionRepository,
            BillerRepository billerRepository) {
        this.promotionRepository = promotionRepository;
        this.billerRepository = billerRepository;


    }

    @PostMapping
    @PreAuthorize("hasRole('ADMIN')")
    public Promotion createPromotion(@RequestBody PromotionCreateRequest request) {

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
        return promotionRepository.save(promotion);
    }

}