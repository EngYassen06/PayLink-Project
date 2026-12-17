package com.paylink.paylink_backend.notification.service;

import com.paylink.paylink_backend.common.entity.Payment;
import com.paylink.paylink_backend.common.entity.User;
import com.paylink.paylink_backend.common.event.PaymentCompletedEvent;
import com.paylink.paylink_backend.common.event.PaymentFailedEvent;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.Locale;
import java.util.Map;

@Component
public class NotificationTemplateService {

    private static final Map<String, String> FAILURE_REASON_MESSAGES = Map.of(
            "BILLER_REFUSED", "The biller refused the payment",
            "AMOUNT_EXCEEDS_DUE", "The payment amount exceeded the bill amount due",
            "BILLER_TIMEOUT", "The biller did not respond in time",
            "INSUFFICIENT_FUNDS", "Insufficient wallet balance"
    );

    public record RenderedTemplate(String subject, String body) {
    }

    public RenderedTemplate renderPaymentCompleted(
            User user,
            Payment payment,
            PaymentCompletedEvent event) {
        String greeting = resolveGreeting(user);
        String paymentRef = resolvePaymentReference(payment, event.paymentId());
        String billerCode = resolveBillerCode(event.billerCode());
        BigDecimal amount = event.amount() != null ? event.amount() : BigDecimal.ZERO;
        BigDecimal fee = event.fee() != null ? event.fee() : BigDecimal.ZERO;
        String billerRef = event.billerReference() != null && !event.billerReference().isBlank()
                ? event.billerReference().trim()
                : "N/A";

        String subject = "PayLink Payment Completed";
        String body = String.format(
                "%sYour payment %s of %s EGP to %s succeeded (fee: %s EGP, ref: %s).",
                greeting,
                paymentRef,
                amount,
                billerCode,
                fee,
                billerRef
        );
        return new RenderedTemplate(subject, body);
    }

    public RenderedTemplate renderPaymentFailed(
            User user,
            Payment payment,
            PaymentFailedEvent event) {
        String greeting = resolveGreeting(user);
        String paymentRef = resolvePaymentReference(payment, event.paymentId());
        String billerCode = resolveBillerCode(event.billerCode());
        BigDecimal amount = event.amount() != null ? event.amount() : BigDecimal.ZERO;
        String reason = formatFailureReason(event.reason());

        String subject = "PayLink Payment Failed";
        String body = String.format(
                "%sYour payment %s of %s EGP to %s failed. Reason: %s.",
                greeting,
                paymentRef,
                amount,
                billerCode,
                reason
        );
        return new RenderedTemplate(subject, body);
    }

    private String resolveGreeting(User user) {
        if (user == null || user.getFullName() == null || user.getFullName().isBlank()) {
            return "";
        }
        return "Hi " + user.getFullName().trim() + ", ";
    }

    private String resolvePaymentReference(Payment payment, Long paymentId) {
        if (payment != null && payment.getPaymentReference() != null
                && !payment.getPaymentReference().isBlank()) {
            return payment.getPaymentReference().trim();
        }
        return paymentId != null ? "PAY-" + paymentId : "UNKNOWN_PAYMENT";
    }

    private String resolveBillerCode(String billerCode) {
        if (billerCode == null || billerCode.isBlank()) {
            return "UNKNOWN_BILLER";
        }
        return billerCode.trim();
    }

    private String formatFailureReason(String rawReason) {
        if (rawReason == null || rawReason.isBlank()) {
            return "Unknown error";
        }
        String trimmed = rawReason.trim();
        String mapped = FAILURE_REASON_MESSAGES.get(trimmed.toUpperCase(Locale.ROOT));
        return mapped != null ? mapped : trimmed;
    }
}