
package com.paylink.mocks.electroco.repositories;

import com.paylink.mocks.electroco.models.ElectricityMeter;
import org.springframework.stereotype.Repository;

import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

@Repository
public class ElectricityMeterRepository {

    private final Map<String, ElectricityMeter> meters =
            new ConcurrentHashMap<>();

    public void save(ElectricityMeter meter) {
        meters.put(meter.getMeterNumber(), meter);
    }

    public Optional<ElectricityMeter> findByMeterNumber(
            String meterNumber
    ) {
        return Optional.ofNullable(meters.get(meterNumber));
    }
}

