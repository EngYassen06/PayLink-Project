package com.paylink.paylink_backend.fee;

import com.paylink.paylink_backend.common.entity.FeeRule;
import com.paylink.paylink_backend.common.entity.FeeTier;
import com.paylink.paylink_backend.common.repository.FeeTierRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ConfigurableFeeServiceTest {

    private FeeTierRepository feeTierRepository;
    private ConfigurableFeeService feeService;

    @BeforeEach
    void setUp() {
        feeTierRepository = mock(FeeTierRepository.class);

        FixedFeeStrategy fixedStrategy = new FixedFeeStrategy();
        PercentageFeeStrategy percentageStrategy = new PercentageFeeStrategy();
        TieredFeeStrategy tieredStrategy = new TieredFeeStrategy(feeTierRepository);

        feeService = new ConfigurableFeeService(
                fixedStrategy,
                percentageStrategy,
                tieredStrategy
        );
    }

    private FeeRule createFeeRule(
            String ruleType,
            BigDecimal fixedAmount,
            BigDecimal percentageRate,
            BigDecimal minFee
    ) {
        FeeRule feeRule = new FeeRule();
        feeRule.setId(1);
        feeRule.setRuleType(ruleType);
        feeRule.setFixedAmount(fixedAmount);
        feeRule.setPercentageRate(percentageRate);
        feeRule.setMinFee(minFee);

        return feeRule;
    }

    private FeeTier createTier(BigDecimal upperBound, BigDecimal feeAmount) {
        FeeTier tier = new FeeTier();
        tier.setUpperBound(upperBound);
        tier.setFeeAmount(feeAmount);

        return tier;
    }

    @Test
    void calculateFee_fixedFee_returnsCorrectBreakdown() {
        FeeRule feeRule = createFeeRule(
                "FIXED",
                new BigDecimal("2.50"),
                null,
                null
        );

        FeeBreakdown result = feeService.calculateFee(
                feeRule,
                new BigDecimal("100.00")
        );

        assertEquals(new BigDecimal("100.00"), result.baseAmount());
        assertEquals(new BigDecimal("2.50"), result.feeAmount());
        assertEquals(new BigDecimal("102.50"), result.totalAmount());
    }

    @Test
    void calculateFee_percentageFee_returnsCorrectBreakdown() {
        FeeRule feeRule = createFeeRule(
                "PERCENTAGE",
                null,
                new BigDecimal("0.015"),
                new BigDecimal("1.00")
        );

        FeeBreakdown result = feeService.calculateFee(
                feeRule,
                new BigDecimal("200.00")
        );

        assertEquals(new BigDecimal("200.00"), result.baseAmount());
        assertEquals(new BigDecimal("3.00"), result.feeAmount());
        assertEquals(new BigDecimal("203.00"), result.totalAmount());
    }

    @Test
    void calculateFee_percentageFee_appliesMinimumFee() {
        FeeRule feeRule = createFeeRule(
                "PERCENTAGE",
                null,
                new BigDecimal("0.015"),
                new BigDecimal("1.00")
        );

        FeeBreakdown result = feeService.calculateFee(
                feeRule,
                new BigDecimal("10.00")
        );

        assertEquals(new BigDecimal("1.00"), result.feeAmount());
        assertEquals(new BigDecimal("11.00"), result.totalAmount());
    }

    @Test
    void calculateFee_tieredFee_returnsCorrectTier() {
        FeeRule feeRule = createFeeRule(
                "TIERED",
                null,
                null,
                null
        );

        List<FeeTier> tiers = List.of(
                createTier(new BigDecimal("200.00"), new BigDecimal("2.00")),
                createTier(null, new BigDecimal("4.00"))
        );

        when(feeTierRepository.findByFeeRule_Id(1))
                .thenReturn(tiers);

        FeeBreakdown result = feeService.calculateFee(
                feeRule,
                new BigDecimal("250.00")
        );

        assertEquals(new BigDecimal("4.00"), result.feeAmount());
        assertEquals(new BigDecimal("254.00"), result.totalAmount());
    }

    @Test
    void calculateFee_tieredFee_exactBoundaryUsesLowerTier() {
        FeeRule feeRule = createFeeRule(
                "TIERED",
                null,
                null,
                null
        );

        List<FeeTier> tiers = List.of(
                createTier(new BigDecimal("200.00"), new BigDecimal("2.00")),
                createTier(null, new BigDecimal("4.00"))
        );

        when(feeTierRepository.findByFeeRule_Id(1))
                .thenReturn(tiers);

        FeeBreakdown result = feeService.calculateFee(
                feeRule,
                new BigDecimal("200.00")
        );

        assertEquals(new BigDecimal("2.00"), result.feeAmount());
    }

    @Test
    void calculateFee_tieredFee_sortsTiersBeforeSelecting() {
        FeeRule feeRule = createFeeRule(
                "TIERED",
                null,
                null,
                null
        );

        // Deliberately supplied in the wrong order.
        List<FeeTier> tiers = List.of(
                createTier(null, new BigDecimal("4.00")),
                createTier(new BigDecimal("200.00"), new BigDecimal("2.00"))
        );

        when(feeTierRepository.findByFeeRule_Id(1))
                .thenReturn(tiers);

        FeeBreakdown result = feeService.calculateFee(
                feeRule,
                new BigDecimal("100.00")
        );

        assertEquals(new BigDecimal("2.00"), result.feeAmount());
    }

    @Test
    void calculateFee_tieredFee_noMatchingTier_throwsException() {
        FeeRule feeRule = createFeeRule(
                "TIERED",
                null,
                null,
                null
        );

        when(feeTierRepository.findByFeeRule_Id(1))
                .thenReturn(List.of(
                        createTier(new BigDecimal("100.00"), new BigDecimal("2.00"))
                ));

        assertThrows(
                IllegalArgumentException.class,
                () -> feeService.calculateFee(
                        feeRule,
                        new BigDecimal("150.00")
                )
        );
    }

    @Test
    void calculateFee_roundsFeeToTwoDecimalPlaces() {
        FeeRule feeRule = createFeeRule(
                "FIXED",
                new BigDecimal("2.555"),
                null,
                null
        );

        FeeBreakdown result = feeService.calculateFee(
                feeRule,
                new BigDecimal("100.00")
        );

        assertEquals(new BigDecimal("2.56"), result.feeAmount());
        assertEquals(new BigDecimal("102.56"), result.totalAmount());
    }

    @Test
    void calculateFee_unsupportedRuleType_throwsException() {
        FeeRule feeRule = createFeeRule(
                "UNKNOWN",
                null,
                null,
                null
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> feeService.calculateFee(
                        feeRule,
                        new BigDecimal("100.00")
                )
        );
    }
}