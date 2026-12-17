package com.paylink.paylink_backend.fee;

import com.paylink.paylink_backend.audit.AuditService;
import com.paylink.paylink_backend.common.entity.Biller;
import com.paylink.paylink_backend.common.entity.Promotion;
import com.paylink.paylink_backend.common.repository.BillerRepository;
import com.paylink.paylink_backend.common.repository.PromotionRepository;
import com.paylink.paylink_backend.common.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import com.paylink.paylink_backend.common.entity.User;
import org.junit.jupiter.api.AfterEach;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import java.util.List;

import java.time.Instant;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class PromotionAdminControllerTest {

    private PromotionRepository promotionRepository;
    private BillerRepository billerRepository;
    private PromotionAdminController controller;

    private Biller biller;

    @BeforeEach
    void setUp() {
        promotionRepository = mock(PromotionRepository.class);
        billerRepository = mock(BillerRepository.class);
        UserRepository userRepository = mock(UserRepository.class);

        controller = new PromotionAdminController(
                promotionRepository,
                billerRepository,
                userRepository,
                mock(AuditService.class)
        );

        User admin = new User();
        admin.setUserId(1);
        admin.setEmail("admin@paylink.local");
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken("admin@paylink.local", null, List.of())
        );
        when(userRepository.findByEmail("admin@paylink.local"))
                .thenReturn(Optional.of(admin));

        biller = new Biller();
        biller.setId(1);
        biller.setCode("ELECTRO");
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    private PromotionCreateRequest validRequest() {
        Instant now = Instant.now();

        return new PromotionCreateRequest(
                1,
                "Summer Promotion",
                now.minusSeconds(3600),
                now.plusSeconds(3600),
                true
        );
    }

    @Test
    void createPromotion_validRequest_createsPromotion() {
        PromotionCreateRequest request = validRequest();

        when(billerRepository.findById(1))
                .thenReturn(Optional.of(biller));

        when(promotionRepository.save(any(Promotion.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        Promotion result = controller.createPromotion(request);

        assertNotNull(result);
        assertEquals("Summer Promotion", result.getName());
        assertEquals(biller, result.getBiller());
        assertTrue(result.getIsEnabled());
        assertNotNull(result.getCreatedAt());

        verify(billerRepository).findById(1);
        verify(promotionRepository).save(any(Promotion.class));
    }

    @Test
    void createPromotion_nullEnabled_defaultsToFalse() {
        Instant now = Instant.now();

        PromotionCreateRequest request = new PromotionCreateRequest(
                1,
                "Default Promotion",
                now.minusSeconds(3600),
                now.plusSeconds(3600),
                null
        );

        when(billerRepository.findById(1))
                .thenReturn(Optional.of(biller));

        when(promotionRepository.save(any(Promotion.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        Promotion result = controller.createPromotion(request);

        assertFalse(result.getIsEnabled());
    }

    @Test
    void createPromotion_nullBillerId_throwsException() {
        PromotionCreateRequest request = new PromotionCreateRequest(
                null,
                "Promotion",
                Instant.now(),
                Instant.now().plusSeconds(3600),
                true
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> controller.createPromotion(request)
        );

        verifyNoInteractions(billerRepository, promotionRepository);
    }

    @Test
    void createPromotion_nullName_throwsException() {
        Instant now = Instant.now();

        PromotionCreateRequest request = new PromotionCreateRequest(
                1,
                null,
                now,
                now.plusSeconds(3600),
                true
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> controller.createPromotion(request)
        );

        verifyNoInteractions(billerRepository, promotionRepository);
    }

    @Test
    void createPromotion_blankName_throwsException() {
        Instant now = Instant.now();

        PromotionCreateRequest request = new PromotionCreateRequest(
                1,
                "   ",
                now,
                now.plusSeconds(3600),
                true
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> controller.createPromotion(request)
        );

        verifyNoInteractions(billerRepository, promotionRepository);
    }

    @Test
    void createPromotion_nullStartDate_throwsException() {
        PromotionCreateRequest request = new PromotionCreateRequest(
                1,
                "Promotion",
                null,
                Instant.now().plusSeconds(3600),
                true
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> controller.createPromotion(request)
        );
    }

    @Test
    void createPromotion_nullEndDate_throwsException() {
        PromotionCreateRequest request = new PromotionCreateRequest(
                1,
                "Promotion",
                Instant.now(),
                null,
                true
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> controller.createPromotion(request)
        );
    }

    @Test
    void createPromotion_endBeforeStart_throwsException() {
        Instant now = Instant.now();

        PromotionCreateRequest request = new PromotionCreateRequest(
                1,
                "Promotion",
                now.plusSeconds(3600),
                now,
                true
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> controller.createPromotion(request)
        );
    }

    @Test
    void createPromotion_endEqualsStart_throwsException() {
        Instant now = Instant.now();

        PromotionCreateRequest request = new PromotionCreateRequest(
                1,
                "Promotion",
                now,
                now,
                true
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> controller.createPromotion(request)
        );
    }

    @Test
    void createPromotion_billerNotFound_throwsException() {
        PromotionCreateRequest request = validRequest();

        when(billerRepository.findById(1))
                .thenReturn(Optional.empty());

        assertThrows(
                IllegalArgumentException.class,
                () -> controller.createPromotion(request)
        );

        verify(promotionRepository, never()).save(any());
    }
}