package com.paylink.mocks.electroco.services;

import com.paylink.mocks.electroco.common.ResourceNotFoundException;
import com.paylink.mocks.electroco.models.Bill;
import com.paylink.mocks.electroco.models.ElectricityMeter;
import com.paylink.mocks.electroco.repositories.BillRepository;
import com.paylink.mocks.electroco.repositories.ElectricityMeterRepository;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.Optional;

@Service
public class BillService {

    private final ElectricityMeterRepository meterRepository;
    private final BillRepository billRepository;
    private final ElectricityBillingService billingService;

    public BillService(
            ElectricityMeterRepository meterRepository,
            BillRepository billRepository,
            ElectricityBillingService billingService
    ) {
        this.meterRepository = meterRepository;
        this.billRepository = billRepository;
        this.billingService = billingService;
    }

    public Bill generateBill(String meterNumber) {
        ElectricityMeter meter = meterRepository
                .findByMeterNumber(meterNumber)
                .orElseThrow(() -> new ResourceNotFoundException("Bill not found for meter number " + meterNumber));

        Optional<Bill> existingBill = billRepository.findByMeterNumber(meterNumber);
        if (existingBill.isPresent() && existingBill.get().getCurrentReading().compareTo(meter.getCurrentReading()) == 0) {
            return existingBill.get();
        }

        BigDecimal consumption = meter.getConsumption();

        if (consumption.compareTo(BigDecimal.ZERO) < 0) {
            throw new IllegalStateException(
                    "Current reading cannot be less than previous reading"
            );
        }

        BigDecimal amountDue =
                billingService.calculateBill(consumption);

        Bill bill = new Bill(
                meter.getMeterNumber(),
                meter.getCustomerName(),
                meter.getPreviousReading(),
                meter.getCurrentReading(),
                amountDue
        );

        billRepository.save(bill);

        return bill;
    }

    public Bill updateReading(
            String meterNumber,
            BigDecimal currentReading
    ) {
        ElectricityMeter meter = meterRepository
                .findByMeterNumber(meterNumber)
                .orElseThrow(() -> new ResourceNotFoundException("Meter not found: " + meterNumber));

        if (currentReading == null ||
                currentReading.compareTo(meter.getPreviousReading()) < 0) {
            throw new IllegalArgumentException(
                    "Current reading must be greater than or equal to previous reading"
            );
        }

        meter.setCurrentReading(currentReading);

        return generateBill(meterNumber);
    }
}