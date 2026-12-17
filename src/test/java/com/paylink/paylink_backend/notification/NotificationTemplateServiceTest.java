package com.paylink.paylink_backend.notification;

import com.paylink.paylink_backend.common.entity.Payment;
import com.paylink.paylink_backend.common.entity.User;
import com.paylink.paylink_backend.common.event.PaymentCompletedEvent;
import com.paylink.paylink_backend.common.event.PaymentFailedEvent;
import com.paylink.paylink_backend.notification.service.NotificationTemplateService;
import com.paylink.paylink_backend.notification.service.NotificationTemplateService.RenderedTemplate;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NotificationTemplateServiceTest {

    private final NotificationTemplateService templateService = new NotificationTemplateService();

    @Test
    void renderPaymentCompleted_includesCustomerNameReferenceAmountFeeAndBillerRef() {
        User user = new User();
        user.setFullName("Sara Ahmed");

        Payment payment = new Payment();
        payment.setPaymentReference("PAY-100");

        PaymentCompletedEvent event = new PaymentCompletedEvent(
                100L, 1L, "ELECTRO", new BigDecimal("350.00"),
                new BigDecimal("2.50"), "BILLER-REF-1", Instant.now(), null, null
        );

        RenderedTemplate rendered = templateService.renderPaymentCompleted(user, payment, event);

        assertEquals("PayLink Payment Completed", rendered.subject());
        assertTrue(rendered.body().contains("Hi Sara Ahmed"));
        assertTrue(rendered.body().contains("PAY-100"));
        assertTrue(rendered.body().contains("350.00"));
        assertTrue(rendered.body().contains("2.50"));
        assertTrue(rendered.body().contains("BILLER-REF-1"));
    }

    @Test
    void renderPaymentFailed_usesFallbackWhenReasonBlank() {
        User user = new User();
        user.setFullName(" ");

        Payment payment = new Payment();
        payment.setPaymentReference("PAY-101");

        PaymentFailedEvent event = new PaymentFailedEvent(
                101L, 1L, "AQUA", new BigDecimal("200.00"), "   ", Instant.now()
        );

        RenderedTemplate rendered = templateService.renderPaymentFailed(user, payment, event);

        assertEquals("PayLink Payment Failed", rendered.subject());
        assertTrue(rendered.body().startsWith("Your payment PAY-101"));
        assertTrue(rendered.body().contains("Unknown error"));
    }
    @Test
    void renderPaymentFailed_mapsInternalReasonCodeAndHandlesNullFields() {
        User user = new User();
        user.setFullName("Omar Ali");

        PaymentFailedEvent event = new PaymentFailedEvent(
                102L, 1L, null, null, "BILLER_REFUSED", Instant.now()
        );

        RenderedTemplate rendered = templateService.renderPaymentFailed(user, null, event);

        assertEquals("PayLink Payment Failed", rendered.subject());
        assertTrue(rendered.body().contains("PAY-102"));
        assertTrue(rendered.body().contains("0 EGP to UNKNOWN_BILLER"));
        assertTrue(rendered.body().contains("The biller refused the payment"));
    }
}