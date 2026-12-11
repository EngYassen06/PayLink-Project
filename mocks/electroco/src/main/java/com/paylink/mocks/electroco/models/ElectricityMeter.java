
package com.paylink.mocks.electroco.models;

import java.math.BigDecimal;

public class ElectricityMeter {

    private String meterNumber;
    private String customerName;
    private BigDecimal previousReading;
    private BigDecimal currentReading;

    public ElectricityMeter() {
    }

    public ElectricityMeter(
            String meterNumber,
            String customerName,
            BigDecimal previousReading,
            BigDecimal currentReading
    ) {
        this.meterNumber = meterNumber;
        this.customerName = customerName;
        this.previousReading = previousReading;
        this.currentReading = currentReading;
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
        return currentReading.subtract(previousReading);
    }

    public void setCurrentReading(BigDecimal currentReading) {
        this.currentReading = currentReading;
    }
}
