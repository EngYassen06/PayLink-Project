package com.paylink.paylink_backend.notification.provider;

public record NotificationMessage(
        Integer userId,
        String recipientPhone,
        String recipientEmail,
        String eventType,
        String subject,
        String body
) {
}