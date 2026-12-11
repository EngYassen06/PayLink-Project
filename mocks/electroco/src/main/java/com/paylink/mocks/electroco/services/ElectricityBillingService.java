
package com.paylink.mocks.electroco.services;

import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;

@Service
public class ElectricityBillingService {

    private static final BigDecimal FIRST_TIER_LIMIT =
            new BigDecimal("100");

    private static final BigDecimal SECOND_TIER_LIMIT =
            new BigDecimal("250");

    private static final BigDecimal FIRST_TIER_RATE =
            new BigDecimal("0.68");

    private static final BigDecimal SECOND_TIER_RATE =
            new BigDecimal("0.78");

    private static final BigDecimal THIRD_TIER_RATE =
            new BigDecimal("0.95");

    public BigDecimal calculateBill(BigDecimal consumption) {

        if (consumption == null ||
                consumption.compareTo(BigDecimal.ZERO) < 0) {
            throw new IllegalArgumentException(
                    "Consumption cannot be negative"
            );
        }

        BigDecimal total = BigDecimal.ZERO;

        // First 100 kWh
        BigDecimal firstTier = consumption.min(FIRST_TIER_LIMIT);

        total = total.add(firstTier.multiply(FIRST_TIER_RATE));

        // From 100 to 250 kWh
        if (consumption.compareTo(FIRST_TIER_LIMIT) > 0) {

            BigDecimal secondTier = consumption
                    .min(SECOND_TIER_LIMIT)
                    .subtract(FIRST_TIER_LIMIT);

            total = total.add(
                    secondTier.multiply(SECOND_TIER_RATE)
            );
        }

        // Above 250 kWh
        if (consumption.compareTo(SECOND_TIER_LIMIT) > 0) {

            BigDecimal thirdTier = consumption.subtract(
                    SECOND_TIER_LIMIT
            );

            total = total.add(
                    thirdTier.multiply(THIRD_TIER_RATE)
            );
        }

        return total.setScale(2, RoundingMode.HALF_UP);
    }
}
