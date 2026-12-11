
package com.paylink.mocks.electroco.models;

import com.paylink.mocks.electroco.models.enums.BillStatus;

import java.math.BigDecimal;
import java.time.LocalDateTime;

public class Bill {

    private String meterNumber;
    private String customerName;

    private BigDecimal previousReading;
    private BigDecimal currentReading;
    private BigDecimal consumption;

    private BigDecimal amountDue;
    private BillStatus status;
    private LocalDateTime generatedAt;

    public Bill(
            String meterNumber,
            String customerName,
            BigDecimal previousReading,
            BigDecimal currentReading,
            BigDecimal amountDue
    ) {
        this.meterNumber = meterNumber;
        this.customerName = customerName;
        this.previousReading = previousReading;
        this.currentReading = currentReading;
        this.consumption = currentReading.subtract(previousReading);
        this.amountDue = amountDue;
        this.status = BillStatus.UNPAID;
        this.generatedAt = LocalDateTime.now();
    }

    public String getMeterNumber() {
        return meterNumber;
    }

    public String getCustomerName() {
        return customerName;
    }

    public BigDecimal getPreviousReading() {
        return previousReading;
    }

    public BigDecimal getCurrentReading() {
        return currentReading;
    }

    public BigDecimal getConsumption() {
        return consumption;
    }

    public BigDecimal getAmountDue() {
        return amountDue;
    }

    public BillStatus getStatus() {
        return status;
    }

    public void setStatus(BillStatus status) {
        this.status = status;
    }

    public LocalDateTime getGeneratedAt() {
        return generatedAt;
    }
}
