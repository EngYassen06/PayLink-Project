package com.paylink.mocks.aquaco.services;

import com.paylink.mocks.aquaco.config.SimulationConfig;
import com.paylink.mocks.aquaco.config.SimulationConfig.FailureMode;
import com.paylink.mocks.aquaco.models.WaterBill;
import com.paylink.mocks.aquaco.models.enums.WaterBillStatus;
import com.paylink.mocks.aquaco.repositories.WaterBillRepository;
import com.paylink.mocks.aquaco.soap.SoapEnvelopeRequest;
import com.paylink.mocks.aquaco.soap.SoapEnvelopeResponse;
import com.paylink.mocks.aquaco.soap.SoapRequestBody;
import com.paylink.mocks.aquaco.soap.SoapResponseBody;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

@Service
public class WaterSoapService {

    private final WaterBillRepository repository;
    private final SimulationConfig simulationConfig;

    public WaterSoapService(WaterBillRepository repository, SimulationConfig simulationConfig) {
        this.repository = repository;
        this.simulationConfig = simulationConfig;
    }

    public ResponseEntity<SoapEnvelopeResponse> dispatch(SoapEnvelopeRequest request) {
        if (request == null || request.getBody() == null) {
            return fault(HttpStatus.BAD_REQUEST, "soap:Client", "Missing SOAP Body");
        }

        SoapRequestBody body = request.getBody();

        if (body.getHealthCheckRequest() != null) {
            return ResponseEntity.ok(new SoapEnvelopeResponse(SoapResponseBody.ofHealth(
                    new SoapResponseBody.HealthCheckResponse("UP", "AquaCo", Instant.now().toString())
            )));
        }
        if (body.getUpdateAdminConfigRequest() != null) {
            return handleAdminConfig(body.getUpdateAdminConfigRequest());
        }
        if (body.getGetSettlementRequest() != null) {
            return handleSettlement();
        }

        // تأخير من 2 لـ 4 ثواني في الوضع الطبيعي
        applySimulation();
        if (simulationConfig.getFailureMode() == FailureMode.ALWAYS_FAIL) {
            return fault(HttpStatus.SERVICE_UNAVAILABLE, "soap:Server", "AquaCo SOAP service is temporarily unavailable");
        }

        if (body.getGetWaterBillRequest() != null) {
            return handleInquiry(body.getGetWaterBillRequest());
        }
        if (body.getPayWaterBillRequest() != null) {
            return handlePayment(body.getPayWaterBillRequest());
        }
        if (body.getGetPaymentStatusRequest() != null) {
            return handlePaymentStatus(body.getGetPaymentStatusRequest());
        }

        return fault(HttpStatus.BAD_REQUEST, "soap:Client", "Unsupported SOAP operation");
    }

    private ResponseEntity<SoapEnvelopeResponse> handleInquiry(SoapRequestBody.GetWaterBillRequest req) {
        if (req.getAccountNumber() == null || req.getAccountNumber().isBlank()) {
            return fault(HttpStatus.BAD_REQUEST, "soap:Client", "accountNumber is required");
        }

        Optional<WaterBill> opt = repository.findByAccountNumber(req.getAccountNumber().trim());
        if (opt.isEmpty()) {
            return fault(HttpStatus.NOT_FOUND, "soap:Client", "No water bill found for account: " + req.getAccountNumber());
        }

        WaterBill b = opt.get();
        return ResponseEntity.ok(new SoapEnvelopeResponse(SoapResponseBody.ofBill(
                new SoapResponseBody.GetWaterBillResponse(
                        b.getBillId(),
                        b.getAccountNumber(),
                        b.getSubscriberName(),
                        b.getAddress(),
                        b.getConsumptionCubicMeters(),
                        b.getAmount(),
                        "EGP",
                        b.getBillingPeriod(),
                        b.getDueDate().toString(),
                        b.getStatus().name(),
                        b.getPaymentRef()
                )
        )));
    }

    private ResponseEntity<SoapEnvelopeResponse> handlePayment(SoapRequestBody.PayWaterBillRequest req) {
        if (req.getBillId() == null || req.getBillId().isBlank() ||
                req.getPaymentRef() == null || req.getPaymentRef().isBlank() ||
                req.getAmount() == null) {
            return fault(HttpStatus.BAD_REQUEST, "soap:Client", "billId, paymentRef, and amount are required");
        }

        String billId = req.getBillId().trim();
        String paymentRef = req.getPaymentRef().trim();

        Optional<WaterBill> paymentRefOwner = repository.findByPaymentRef(paymentRef);
        if (paymentRefOwner.isPresent() && !paymentRefOwner.get().getBillId().equals(billId)) {
            return fault(HttpStatus.CONFLICT, "soap:Client",
                    "paymentRef is already used by a different bill");
        }

        Optional<WaterBill> opt = repository.findByBillId(billId);
        if (opt.isEmpty()) {
            return fault(HttpStatus.NOT_FOUND, "soap:Client", "Water bill not found: " + req.getBillId());
        }

        WaterBill bill = opt.get();
        synchronized (bill) {
            if (bill.getStatus() == WaterBillStatus.PAID) {
                if (req.getPaymentRef().trim().equals(bill.getPaymentRef())) {
                    repository.save(bill);
                    return okPayment(bill, "Bill already paid (idempotent response)");
                }
                return fault(HttpStatus.CONFLICT, "soap:Client", "Bill already paid with a different paymentRef");
            }

            if (req.getAmount().compareTo(BigDecimal.ZERO) <= 0) {
                return rejectedPayment(bill, paymentRef, req.getAmount(),
                        "Payment amount must be greater than zero");
            }
            if (req.getAmount().compareTo(bill.getAmount()) > 0) {
                return rejectedPayment(bill, paymentRef, req.getAmount(),
                        "Payment amount (" + req.getAmount() + ") exceeds bill amount (" + bill.getAmount() + ")");
            }
            if (req.getAmount().compareTo(bill.getAmount()) < 0) {
                return rejectedPayment(bill, paymentRef, req.getAmount(),
                        "Partial payment is not allowed; expected exact bill amount (" + bill.getAmount() + ")");
            }

            bill.setStatus(WaterBillStatus.PAID);
            bill.setPaymentRef(paymentRef);
            bill.setPaidAt(Instant.now());
            repository.save(bill);

            return okPayment(bill, "Water bill paid successfully");
        }
    }

    private ResponseEntity<SoapEnvelopeResponse> rejectedPayment(
            WaterBill bill,
            String paymentRef,
            BigDecimal amount,
            String message
    ) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(new SoapEnvelopeResponse(
                SoapResponseBody.ofPayment(new SoapResponseBody.PayWaterBillResponse(
                        bill.getBillId(),
                        bill.getAccountNumber(),
                        paymentRef,
                        amount,
                        "EGP",
                        "REJECTED",
                        null,
                        message
                ))
        ));
    }

    private ResponseEntity<SoapEnvelopeResponse> handlePaymentStatus(SoapRequestBody.GetPaymentStatusRequest req) {
        if (req.getPaymentRef() == null || req.getPaymentRef().isBlank()) {
            return fault(HttpStatus.BAD_REQUEST, "soap:Client", "paymentRef is required");
        }

        Optional<WaterBill> opt = repository.findByPaymentRef(req.getPaymentRef().trim());
        if (opt.isEmpty()) {
            return fault(HttpStatus.NOT_FOUND, "soap:Client",
                    "No payment found for paymentRef: " + req.getPaymentRef());
        }

        WaterBill bill = opt.get();
        return ResponseEntity.ok(new SoapEnvelopeResponse(SoapResponseBody.ofPaymentStatus(
                new SoapResponseBody.GetPaymentStatusResponse(
                        bill.getPaymentRef(),
                        bill.getBillId(),
                        bill.getStatus().name(),
                        bill.getAmount(),
                        "EGP",
                        bill.getPaidAt() != null ? bill.getPaidAt().toString() : null
                )
        )));
    }

    private ResponseEntity<SoapEnvelopeResponse> handleSettlement() {
        List<WaterBill> paidBills = repository.findAll().stream()
                .filter(b -> b.getStatus() == WaterBillStatus.PAID)
                .sorted(Comparator.comparing(WaterBill::getPaidAt))
                .toList();

        BigDecimal totalAmount = paidBills.stream()
                .map(WaterBill::getAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        List<SoapResponseBody.PayWaterBillResponse> txs = paidBills.stream()
                .map(b -> new SoapResponseBody.PayWaterBillResponse(
                        b.getBillId(),
                        b.getAccountNumber(),
                        b.getPaymentRef(),
                        b.getAmount(),
                        "EGP",
                        b.getStatus().name(),
                        b.getPaidAt().toString(),
                        "Settled"
                ))
                .toList();

        return ResponseEntity.ok(new SoapEnvelopeResponse(SoapResponseBody.ofSettlement(
                new SoapResponseBody.GetSettlementResponse("EGP", paidBills.size(), totalAmount, txs)
        )));
    }

    private ResponseEntity<SoapEnvelopeResponse> handleAdminConfig(SoapRequestBody.UpdateAdminConfigRequest req) {
        if (req.getDelayMs() != null) {
            simulationConfig.setDelayMs(req.getDelayMs());
        }
        if (req.getFailureMode() != null) {
            simulationConfig.setFailureMode(req.getFailureMode());
        }
        String effectiveDelay = simulationConfig.getConfiguredDelayMs() != null
                ? simulationConfig.getConfiguredDelayMs() + "ms"
                : "RANDOM(2000-4000ms)";

        return ResponseEntity.ok(new SoapEnvelopeResponse(SoapResponseBody.ofConfig(
                new SoapResponseBody.UpdateAdminConfigResponse(
                        effectiveDelay,
                        simulationConfig.getFailureMode().name(),
                        "Simulation configuration updated"
                )
        )));
    }

    private void applySimulation() {
        long delay = simulationConfig.resolveEffectiveDelayMs();
        if (delay > 0) {
            try {
                Thread.sleep(delay);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }

    private ResponseEntity<SoapEnvelopeResponse> okPayment(WaterBill bill, String msg) {
        return ResponseEntity.ok(new SoapEnvelopeResponse(SoapResponseBody.ofPayment(
                new SoapResponseBody.PayWaterBillResponse(
                        bill.getBillId(),
                        bill.getAccountNumber(),
                        bill.getPaymentRef(),
                        bill.getAmount(),
                        "EGP",
                        bill.getStatus().name(),
                        bill.getPaidAt().toString(),
                        msg
                )
        )));
    }

    private ResponseEntity<SoapEnvelopeResponse> fault(HttpStatus status, String code, String msg) {
        return ResponseEntity.status(status)
                .body(new SoapEnvelopeResponse(SoapResponseBody.ofFault(code, msg)));
    }
}