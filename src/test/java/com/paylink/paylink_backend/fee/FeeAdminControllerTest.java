package com.paylink.paylink_backend.fee;

import com.paylink.paylink_backend.audit.AuditService;
import com.paylink.paylink_backend.common.entity.FeeRule;
import com.paylink.paylink_backend.common.repository.FeeRuleRepository;
import com.paylink.paylink_backend.common.repository.FeeTierRepository;
import com.paylink.paylink_backend.common.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import com.paylink.paylink_backend.common.entity.User;
import org.junit.jupiter.api.AfterEach;
import org.mockito.InOrder;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;


import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class FeeAdminControllerTest {

    private FeeRuleRepository feeRuleRepository;
    private FeeTierRepository feeTierRepository;
    private FeeAdminController controller;

    @BeforeEach
    void setUp() {
        feeRuleRepository = mock(FeeRuleRepository.class);
        feeTierRepository = mock(FeeTierRepository.class);
        UserRepository userRepository = mock(UserRepository.class);

        controller = new FeeAdminController(
                feeRuleRepository,
                feeTierRepository,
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
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }


    private FeeRule createFeeRule(Integer id, String ruleType) {
        FeeRule feeRule = new FeeRule();
        feeRule.setId(id);
        feeRule.setRuleType(ruleType);
        return feeRule;
    }

    @Test
    void getAllFees_returnsAllFeeRules() {
        List<FeeRule> rules = List.of(
                createFeeRule(1, "FIXED"),
                createFeeRule(2, "PERCENTAGE")
        );

        when(feeRuleRepository.findAll()).thenReturn(rules);

        List<FeeRule> result = controller.getAllFees();

        assertEquals(2, result.size());
        assertEquals(rules, result);
        verify(feeRuleRepository).findAll();
    }

    @Test
    void updateFee_fixedRule_updatesFixedAmount() {
        FeeRule feeRule = createFeeRule(1, "FIXED");

        FeeUpdateRequest request = new FeeUpdateRequest(
                1,
                new BigDecimal("3.50"),
                null,
                null,
                null
        );

        when(feeRuleRepository.findById(1)).thenReturn(Optional.of(feeRule));
        when(feeRuleRepository.save(any(FeeRule.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        FeeRule result = controller.updateFee(request);

        assertEquals(new BigDecimal("3.50"), result.getFixedAmount());
        verify(feeRuleRepository).save(feeRule);
    }

    @Test
    void updateFee_fixedRule_negativeAmount_throwsException() {
        FeeRule feeRule = createFeeRule(1, "FIXED");

        FeeUpdateRequest request = new FeeUpdateRequest(
                1,
                new BigDecimal("-1.00"),
                null,
                null,
                null
        );

        when(feeRuleRepository.findById(1)).thenReturn(Optional.of(feeRule));

        assertThrows(
                IllegalArgumentException.class,
                () -> controller.updateFee(request)
        );

        verify(feeRuleRepository, never()).save(any());
    }

    @Test
    void updateFee_fixedRule_nullAmount_throwsException() {
        FeeRule feeRule = createFeeRule(1, "FIXED");

        FeeUpdateRequest request = new FeeUpdateRequest(
                1, null, null, null, null
        );

        when(feeRuleRepository.findById(1)).thenReturn(Optional.of(feeRule));

        assertThrows(
                IllegalArgumentException.class,
                () -> controller.updateFee(request)
        );
    }

    @Test
    void updateFee_percentageRule_updatesRateAndMinimum() {
        FeeRule feeRule = createFeeRule(2, "PERCENTAGE");

        FeeUpdateRequest request = new FeeUpdateRequest(
                2,
                null,
                new BigDecimal("0.015"),
                new BigDecimal("1.00"),
                null
        );

        when(feeRuleRepository.findById(2)).thenReturn(Optional.of(feeRule));
        when(feeRuleRepository.save(any(FeeRule.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        FeeRule result = controller.updateFee(request);

        assertEquals(new BigDecimal("0.015"), result.getPercentageRate());
        assertEquals(new BigDecimal("1.00"), result.getMinFee());
        verify(feeRuleRepository).save(feeRule);
    }

    @Test
    void updateFee_percentageRule_negativeRate_throwsException() {
        FeeRule feeRule = createFeeRule(2, "PERCENTAGE");

        FeeUpdateRequest request = new FeeUpdateRequest(
                2,
                null,
                new BigDecimal("-0.01"),
                BigDecimal.ONE,
                null
        );

        when(feeRuleRepository.findById(2)).thenReturn(Optional.of(feeRule));

        assertThrows(
                IllegalArgumentException.class,
                () -> controller.updateFee(request)
        );

        verify(feeRuleRepository, never()).save(any());
    }

    @Test
    void updateFee_percentageRule_nullMinimum_throwsException() {
        FeeRule feeRule = createFeeRule(2, "PERCENTAGE");

        FeeUpdateRequest request = new FeeUpdateRequest(
                2,
                null,
                new BigDecimal("0.015"),
                null,
                null
        );

        when(feeRuleRepository.findById(2)).thenReturn(Optional.of(feeRule));

        assertThrows(
                IllegalArgumentException.class,
                () -> controller.updateFee(request)
        );
    }

    @Test
    void updateFee_tieredRule_replacesExistingTiers() {
        FeeRule feeRule = createFeeRule(3, "TIERED");

        FeeUpdateRequest request = new FeeUpdateRequest(
                3,
                null,
                null,
                null,
                List.of(
                        new FeeUpdateRequest.TierRequest(
                                new BigDecimal("200.00"),
                                new BigDecimal("2.00")
                        ),
                        new FeeUpdateRequest.TierRequest(
                                null,
                                new BigDecimal("4.00")
                        )
                )
        );

        when(feeRuleRepository.findById(3)).thenReturn(Optional.of(feeRule));
        when(feeRuleRepository.save(any(FeeRule.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        FeeRule result = controller.updateFee(request);

        assertNotNull(result);

        InOrder inOrder = inOrder(feeTierRepository);
        inOrder.verify(feeTierRepository).deleteByFeeRule_Id(3);
        inOrder.verify(feeTierRepository).flush();
        inOrder.verify(feeTierRepository, times(2)).save(any());
        verify(feeRuleRepository).save(feeRule);
    }

    @Test
    void updateFee_tieredRule_emptyTiers_throwsException() {
        FeeRule feeRule = createFeeRule(3, "TIERED");

        FeeUpdateRequest request = new FeeUpdateRequest(
                3, null, null, null, List.of()
        );

        when(feeRuleRepository.findById(3)).thenReturn(Optional.of(feeRule));

        assertThrows(
                IllegalArgumentException.class,
                () -> controller.updateFee(request)
        );

        verify(feeTierRepository, never()).deleteByFeeRule_Id(any());
    }

    @Test
    void updateFee_tieredRule_finalTierHasUpperBound_throwsException() {
        FeeRule feeRule = createFeeRule(3, "TIERED");

        FeeUpdateRequest request = new FeeUpdateRequest(
                3,
                null,
                null,
                null,
                List.of(
                        new FeeUpdateRequest.TierRequest(
                                new BigDecimal("200.00"),
                                new BigDecimal("2.00")
                        )
                )
        );

        when(feeRuleRepository.findById(3)).thenReturn(Optional.of(feeRule));

        assertThrows(
                IllegalArgumentException.class,
                () -> controller.updateFee(request)
        );
    }

    @Test
    void updateFee_tieredRule_negativeTierFee_throwsException() {
        FeeRule feeRule = createFeeRule(3, "TIERED");

        FeeUpdateRequest request = new FeeUpdateRequest(
                3,
                null,
                null,
                null,
                List.of(
                        new FeeUpdateRequest.TierRequest(
                                null,
                                new BigDecimal("-1.00")
                        )
                )
        );

        when(feeRuleRepository.findById(3)).thenReturn(Optional.of(feeRule));

        assertThrows(
                IllegalArgumentException.class,
                () -> controller.updateFee(request)
        );
    }

    @Test
    void updateFee_tieredRule_nonPositiveUpperBound_throwsException() {
        FeeRule feeRule = createFeeRule(3, "TIERED");

        FeeUpdateRequest request = new FeeUpdateRequest(
                3,
                null,
                null,
                null,
                List.of(
                        new FeeUpdateRequest.TierRequest(
                                BigDecimal.ZERO,
                                new BigDecimal("2.00")
                        ),
                        new FeeUpdateRequest.TierRequest(
                                null,
                                new BigDecimal("4.00")
                        )
                )
        );

        when(feeRuleRepository.findById(3)).thenReturn(Optional.of(feeRule));

        assertThrows(
                IllegalArgumentException.class,
                () -> controller.updateFee(request)
        );
    }

    @Test
    void updateFee_ruleNotFound_throwsException() {
        FeeUpdateRequest request = new FeeUpdateRequest(
                99,
                new BigDecimal("2.50"),
                null,
                null,
                null
        );

        when(feeRuleRepository.findById(99)).thenReturn(Optional.empty());

        assertThrows(
                IllegalArgumentException.class,
                () -> controller.updateFee(request)
        );

        verify(feeRuleRepository, never()).save(any());
    }
}