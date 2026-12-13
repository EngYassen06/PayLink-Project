package com.paylink.mocks.toupnet.models;

import com.paylink.mocks.toupnet.dtos.TopUpCallbackPayload;
import com.paylink.mocks.toupnet.models.enums.TopUpStatus;
import java.math.BigDecimal;
import java.time.Instant;

public class TopUpTransaction {

    private final String paymentRef;
    private final String phoneNumber;
    private final String operator;
    private final BigDecimal amount;
    private final String callbackUrl;
    private volatile TopUpStatus status;
    private volatile boolean callbackDelivered;
    private volatile String failureReason;
    private final Instant createdAt;
    private volatile Instant completedAt;
    private volatile TopUpCallbackPayload callbackPayload;

    public TopUpTransaction(String paymentRef, String phoneNumber, String operator, BigDecimal amount, String callbackUrl) {
        this.paymentRef = paymentRef;
        this.phoneNumber = phoneNumber;
        this.operator = operator;
        this.amount = amount;
        this.callbackUrl = callbackUrl;
        this.status = TopUpStatus.PENDING;
        this.callbackDelivered = false;
        this.createdAt = Instant.now();
    }

    public String getPaymentRef() { return paymentRef; }
    public String getPhoneNumber() { return phoneNumber; }
    public String getOperator() { return operator; }
    public BigDecimal getAmount() { return amount; }
    public String getCallbackUrl() { return callbackUrl; }

    public TopUpStatus getStatus() { return status; }
    public void setStatus(TopUpStatus status) { this.status = status; }

    public boolean isCallbackDelivered() { return callbackDelivered; }
    public void setCallbackDelivered(boolean callbackDelivered) { this.callbackDelivered = callbackDelivered; }

    public String getFailureReason() { return failureReason; }
    public void setFailureReason(String failureReason) { this.failureReason = failureReason; }

    public Instant getCreatedAt() { return createdAt; }

    public Instant getCompletedAt() { return completedAt; }
    public void setCompletedAt(Instant completedAt) { this.completedAt = completedAt; }

    public TopUpCallbackPayload getCallbackPayload() { return callbackPayload; }
    public void setCallbackPayload(TopUpCallbackPayload callbackPayload) { this.callbackPayload = callbackPayload; }
}