package com.paylink.mocks.toupnet.services;

import com.paylink.mocks.toupnet.common.ConflictException;
import com.paylink.mocks.toupnet.common.ResourceNotFoundException;
import com.paylink.mocks.toupnet.dtos.TopUpRequest;
import com.paylink.mocks.toupnet.dtos.TopUpResponse;
import com.paylink.mocks.toupnet.models.TopUpTransaction;
import com.paylink.mocks.toupnet.repositories.TopUpRepository;
import org.springframework.stereotype.Service;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;

import java.util.concurrent.atomic.AtomicBoolean;

@Service
public class TopUpService {

    private final TopUpRepository topUpRepository;
    private final TopUpAsyncWorker asyncWorker;
    private final RestClient restClient = RestClient.create();

    public TopUpService(TopUpRepository topUpRepository, TopUpAsyncWorker asyncWorker) {
        this.topUpRepository = topUpRepository;
        this.asyncWorker = asyncWorker;
    }

    public TopUpResponse initiateTopUp(TopUpRequest request) {
        AtomicBoolean isNew = new AtomicBoolean(false);

        TopUpTransaction tx = topUpRepository.compute(request.paymentRef(), (ref, existing) -> {
            if (existing != null) {
                boolean samePhone = existing.getPhoneNumber().equals(request.phoneNumber());
                boolean sameAmount = existing.getAmount().compareTo(request.amount()) == 0;
                if (!samePhone || !sameAmount) {
                    throw new ConflictException("paymentRef already exists with different phoneNumber or amount");
                }
                return existing;
            }
            isNew.set(true);
            String operator = detectOperator(request.phoneNumber());
            return new TopUpTransaction(ref, request.phoneNumber(), operator, request.amount(), request.callbackUrl());
        });

        if (isNew.get()) {
            asyncWorker.executeTopUpAndCallback(tx);
        }

        return toResponse(tx);
    }

    public TopUpResponse getTopUpStatus(String paymentRef) {
        TopUpTransaction tx = topUpRepository.findByPaymentRef(paymentRef)
                .orElseThrow(() -> new ResourceNotFoundException("Top-up transaction not found for paymentRef: " + paymentRef));
        return toResponse(tx);
    }

    public void replayCallback(String paymentRef) {
        TopUpTransaction tx = topUpRepository.findByPaymentRef(paymentRef)
                .orElseThrow(() -> new ResourceNotFoundException("Top-up transaction not found for paymentRef: " + paymentRef));
        if (tx.getCallbackUrl() == null || tx.getCallbackUrl().isBlank()) {
            throw new ConflictException("Transaction has no callbackUrl");
        }
        if (tx.getStatus() == com.paylink.mocks.toupnet.models.enums.TopUpStatus.PENDING
                || tx.getCallbackPayload() == null) {
            throw new ConflictException("Transaction has no final callback result to replay");
        }

        restClient.post()
                .uri(tx.getCallbackUrl())
                .contentType(MediaType.APPLICATION_JSON)
                .body(tx.getCallbackPayload())
                .retrieve()
                .toBodilessEntity();
    }

    private String detectOperator(String phone) {
        if (phone.startsWith("010")) return "VODAFONE";
        if (phone.startsWith("011")) return "ETISALAT";
        if (phone.startsWith("012")) return "ORANGE";
        if (phone.startsWith("015")) return "WE";
        return "UNKNOWN";
    }

    private TopUpResponse toResponse(TopUpTransaction tx) {
        String msg = switch (tx.getStatus()) {
            case PENDING -> "Top-up request accepted and is being processed";
            case SUCCESS -> "Top-up completed successfully";
            case FAILED -> tx.getFailureReason() != null ? tx.getFailureReason() : "Top-up failed";
        };
        return new TopUpResponse(
                tx.getPaymentRef(),
                tx.getPhoneNumber(),
                tx.getOperator(),
                tx.getAmount(),
                "EGP",
                tx.getStatus().name(),
                tx.isCallbackDelivered(),
                msg
        );
    }
}