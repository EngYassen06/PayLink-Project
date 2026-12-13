package com.paylink.mocks.aquaco.models;

import com.paylink.mocks.aquaco.models.enums.WaterBillStatus;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

public class WaterBill {

    private final String billId;
    private final String accountNumber;
    private final String subscriberName;
    private final String address;
    private final double consumptionCubicMeters;
    private final BigDecimal amount;
    private final String billingPeriod;
    private final LocalDate dueDate;

    private volatile WaterBillStatus status;
    private volatile String paymentRef;
    private volatile Instant paidAt;

    public WaterBill(
            String billId,
            String accountNumber,
            String subscriberName,
            String address,
            double consumptionCubicMeters,
            BigDecimal amount,
            String billingPeriod,
            LocalDate dueDate
    ) {
        this.billId = billId;
        this.accountNumber = accountNumber;
        this.subscriberName = subscriberName;
        this.address = address;
        this.consumptionCubicMeters = consumptionCubicMeters;
        this.amount = amount;
        this.billingPeriod = billingPeriod;
        this.dueDate = dueDate;
        this.status = WaterBillStatus.UNPAID;
    }

    public String getBillId() { return billId; }
    public String getAccountNumber() { return accountNumber; }
    public String getSubscriberName() { return subscriberName; }
    public String getAddress() { return address; }
    public double getConsumptionCubicMeters() { return consumptionCubicMeters; }
    public BigDecimal getAmount() { return amount; }
    public String getBillingPeriod() { return billingPeriod; }
    public LocalDate getDueDate() { return dueDate; }

    public WaterBillStatus getStatus() { return status; }
    public void setStatus(WaterBillStatus status) { this.status = status; }

    public String getPaymentRef() { return paymentRef; }
    public void setPaymentRef(String paymentRef) { this.paymentRef = paymentRef; }

    public Instant getPaidAt() { return paidAt; }
    public void setPaidAt(Instant paidAt) { this.paidAt = paidAt; }
}