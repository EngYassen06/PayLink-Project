package com.paylink.paylink_backend.notification.service;

import com.paylink.paylink_backend.common.entity.Payment;
import com.paylink.paylink_backend.common.entity.User;
import com.paylink.paylink_backend.common.event.PaymentCompletedEvent;
import com.paylink.paylink_backend.common.event.PaymentFailedEvent;
import org.springframework.stereotype.Component;

@Component
public class NotificationTemplateService {

    public record RenderedTemplate(String subject, String body) {
    }

    public RenderedTemplate renderPaymentCompleted(
            User user,
            Payment payment,
            PaymentCompletedEvent event) {
        String greeting = resolveGreeting(user);
        String billerRef = event.billerReference() != null && !event.billerReference().isBlank()
                ? event.billerReference()
                : "N/A";

        String subject = "PayLink Payment Completed";
        String body = String.format(
                "%sYour payment %s of %s EGP to %s succeeded (fee: %s EGP, ref: %s).",
                greeting,
                payment.getPaymentReference(),
                event.amount(),
                event.billerCode(),
                event.fee(),
                billerRef
        );
        return new RenderedTemplate(subject, body);
    }

    public RenderedTemplate renderPaymentFailed(
            User user,
            Payment payment,
            PaymentFailedEvent event) {
        String greeting = resolveGreeting(user);
        String reason = event.reason() != null && !event.reason().isBlank()
                ? event.reason()
                : "Unknown error";

        String subject = "PayLink Payment Failed";
        String body = String.format(
                "%sYour payment %s of %s EGP to %s failed. Reason: %s.",
                greeting,
                payment.getPaymentReference(),
                event.amount(),
                event.billerCode(),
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
}