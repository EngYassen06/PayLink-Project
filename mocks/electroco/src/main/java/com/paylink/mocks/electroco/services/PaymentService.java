package com.paylink.mocks.electroco.services;

import com.paylink.mocks.electroco.common.BadRequestException;
import com.paylink.mocks.electroco.common.ConflictException;
import com.paylink.mocks.electroco.common.FailureMode;
import com.paylink.mocks.electroco.common.ResourceNotFoundException;
import com.paylink.mocks.electroco.config.SimulationConfig;
import com.paylink.mocks.electroco.dtos.PaymentRequest;
import com.paylink.mocks.electroco.dtos.PaymentResponse;
import com.paylink.mocks.electroco.models.Bill;
import com.paylink.mocks.electroco.models.Payment;
import com.paylink.mocks.electroco.models.enums.BillStatus;
import com.paylink.mocks.electroco.models.enums.PaymentStatus;
import com.paylink.mocks.electroco.repositories.PaymentRepository;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;

@Service
public class PaymentService {

    private final PaymentRepository paymentRepository;
    private final BillService billService;
    private final SimulationConfig simulationConfig;
    private final SimulationService simulationService;

    public PaymentService(PaymentRepository paymentRepository,
                          BillService billService,
                          SimulationConfig simulationConfig,
                          SimulationService simulationService) {
        this.paymentRepository = paymentRepository;
        this.billService = billService;
        this.simulationConfig = simulationConfig;
        this.simulationService = simulationService;
    }

    public PaymentResponse processPayment(PaymentRequest request) {
        simulationService.applyConfiguredDelay();
        BigDecimal requestedAmount = BigDecimal.valueOf(request.amountPiasters(), 2);

        synchronized (request.meterId().intern()) {
            Payment result = paymentRepository.compute(request.transactionRef(), (ref, existing) -> {
                if (existing != null) {
                    boolean sameMeter = existing.getMeterNumber().equals(request.meterId());
                    boolean sameAmount = existing.getAmount().compareTo(requestedAmount) == 0;
                    if (sameMeter && sameAmount) {
                        return existing;
                    }
                    throw new ConflictException("Payment reference already exists with different request data");
                }

                Bill bill = billService.generateBill(request.meterId());

                if (bill.getStatus() == BillStatus.PAID) {
                    throw new BadRequestException("Bill is already paid for meter number " + request.meterId());
                }

                if (bill.getAmountDue().compareTo(requestedAmount) != 0) {
                    throw new BadRequestException("Payment amount must match bill amount due: " + bill.getAmountDue());
                }

                Payment payment = new Payment(ref, request.meterId(), requestedAmount);

                if (simulationConfig.getFailureMode() == FailureMode.ALWAYS_FAIL) {
                    payment.setStatus(PaymentStatus.FAILED);
                    return payment;
                }

                bill.setStatus(BillStatus.PAID);
                payment.setStatus(PaymentStatus.SUCCESS);
                return payment;
            });

            return toResponse(result);
        }
    }

    public PaymentResponse getPaymentStatus(String transactionRef) {
        Payment payment = paymentRepository.findByPaymentRef(transactionRef)
                .orElseThrow(() -> new ResourceNotFoundException("No payment exists for reference " + transactionRef));
        return toResponse(payment);
    }

    private PaymentResponse toResponse(Payment p) {
        String msg = p.getStatus() == PaymentStatus.SUCCESS
                ? "Payment completed successfully"
                : "Payment was rejected by ElectroCo";

        return new PaymentResponse(
                p.getPaymentRef(),
                p.getMeterNumber(),
                p.getAmount().movePointRight(2).longValueExact(),
                "EGP",
                p.getStatus(),
                msg
        );
    }
}
