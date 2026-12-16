package com.paylink.paylink_backend.notification.provider;

import com.paylink.paylink_backend.common.entity.NotificationChannel;

public interface NotificationSender {

    NotificationChannel channel();

    void send(NotificationMessage message);
}