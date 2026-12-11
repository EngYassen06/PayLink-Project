package com.paylink.mocks.aquaco.services;

import com.paylink.mocks.aquaco.common.ConflictException;
import com.paylink.mocks.aquaco.common.FailureMode;
import com.paylink.mocks.aquaco.common.ResourceNotFoundException;
import com.paylink.mocks.aquaco.common.ServiceUnavailableException;
import com.paylink.mocks.aquaco.config.SimulationConfig;
import com.paylink.mocks.aquaco.dtos.PayWaterBillRequest;
import com.paylink.mocks.aquaco.dtos.PayWaterBillResponse;
import com.paylink.mocks.aquaco.dtos.WaterBillResponse;
import com.paylink.mocks.aquaco.models.WaterBill;
import com.paylink.mocks.aquaco.models.enums.WaterBillStatus;
import com.paylink.mocks.aquaco.repositories.WaterBillRepository;
import org.springframework.stereotype.Service;

import java.time.Instant;

@Service
public class WaterBillService {

    private final WaterBillRepository repository;
    private final SimulationConfig simulationConfig;

    public WaterBillService(WaterBillRepository repository, SimulationConfig simulationConfig) {
        this.repository = repository;
        this.simulationConfig = simulationConfig;
    }

    public WaterBillResponse getBillByAccountNumber(String accountNumber) {
        applySimulation();
        WaterBill bill = repository.findByAccountNumber(accountNumber)
                .orElseThrow(() -> new ResourceNotFoundException("No water bill found for account: " + accountNumber));
        return toBillResponse(bill);
    }

    public PayWaterBillResponse payBill(String billId, PayWaterBillRequest request) {
        applySimulation();

        WaterBill bill = repository.findByBillId(billId)
                .orElseThrow(() -> new ResourceNotFoundException("Water bill not found: " + billId));

        synchronized (bill) {
            if (bill.getStatus() == WaterBillStatus.PAID) {
                if (request.paymentRef().equals(bill.getPaymentRef())) {
                    return toPayResponse(bill, "Bill already paid (idempotent response)");
                }
                throw new ConflictException("Water bill " + billId + " is already paid with a different paymentRef");
            }

            if (bill.getAmount().compareTo(request.amount()) != 0) {
                throw new IllegalArgumentException(
                        "Payment amount (" + request.amount() + ") does not match bill amount (" + bill.getAmount() + ")"
                );
            }

            bill.setStatus(WaterBillStatus.PAID);
            bill.setPaymentRef(request.paymentRef());
            bill.setPaidAt(Instant.now());

            return toPayResponse(bill, "Water bill paid successfully");
        }
    }

    private void applySimulation() {
        long delay = simulationConfig.getDelayMs();
        if (delay > 0) {
            try {
                Thread.sleep(delay);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        if (simulationConfig.getFailureMode() == FailureMode.ALWAYS_FAIL) {
            throw new ServiceUnavailableException("Aqua service is temporarily unavailable (simulated failure)");
        }
    }

    private WaterBillResponse toBillResponse(WaterBill bill) {
        return new WaterBillResponse(
                bill.getBillId(),
                bill.getAccountNumber(),
                bill.getSubscriberName(),
                bill.getAddress(),
                bill.getConsumptionCubicMeters(),
                bill.getAmount(),
                "EGP",
                bill.getBillingPeriod(),
                bill.getDueDate(),
                bill.getStatus().name()
        );
    }

    private PayWaterBillResponse toPayResponse(WaterBill bill, String message) {
        return new PayWaterBillResponse(
                bill.getBillId(),
                bill.getAccountNumber(),
                bill.getPaymentRef(),
                bill.getAmount(),
                "EGP",
                bill.getStatus().name(),
                bill.getPaidAt(),
                message
        );
    }
}