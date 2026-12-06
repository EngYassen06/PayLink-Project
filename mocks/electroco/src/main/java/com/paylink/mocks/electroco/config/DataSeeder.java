package com.paylink.mocks.electroco.config;

import com.paylink.mocks.electroco.models.ElectricityMeter;
import com.paylink.mocks.electroco.repositories.ElectricityMeterRepository;
import com.paylink.mocks.electroco.services.BillService;
import org.springframework.boot.CommandLineRunner;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;

@Component
public class DataSeeder implements CommandLineRunner {

    private final ElectricityMeterRepository meterRepository;
    private final BillService billService;

    public DataSeeder(ElectricityMeterRepository meterRepository, BillService billService) {
        this.meterRepository = meterRepository;
        this.billService = billService;
    }

    @Override
    public void run(String... args) {
        meterRepository.save(new ElectricityMeter("12345", "Ahmed Mohamed", new BigDecimal("1500"), new BigDecimal("1800")));
        meterRepository.save(new ElectricityMeter("67890", "Mohamed Ali", new BigDecimal("2000"), new BigDecimal("2100")));
        meterRepository.save(new ElectricityMeter("11223", "Sara Ahmed", new BigDecimal("500"), new BigDecimal("560")));

        billService.generateBill("12345");
        billService.generateBill("67890");
        billService.generateBill("11223");

        System.out.println("ElectroCo meters and initial bills seeded successfully!");
    }
}