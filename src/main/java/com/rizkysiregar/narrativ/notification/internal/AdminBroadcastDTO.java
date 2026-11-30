package com.rizkysiregar.narrativ.notification.internal;

import com.rizkysiregar.narrativ.notification.internal.NotificationBroadcastEntity;
import com.rizkysiregar.narrativ.notification.internal.BroadcastAudience;
import com.rizkysiregar.narrativ.notification.internal.BroadcastStatus;

import java.time.Instant;

public record AdminBroadcastDTO(
        String id,
        String adminId,
        String adminUsername,
        String topic,
        BroadcastAudience audience,
        String title,
        String body,
        BroadcastStatus status,
        String fcmResponse,
        String error,
        int sentCount,
        int invalidatedCount,
        int failedCount,
        Instant createdAt
) {
    public static AdminBroadcastDTO from(NotificationBroadcastEntity entity, String adminUsername) {
        return new AdminBroadcastDTO(entity.getId().toString(), entity.getAdminId().toString(), adminUsername,
                entity.getTopic(), entity.getAudience(), entity.getTitle(), entity.getBody(), entity.getStatus(),
                entity.getFcmResponse(), entity.getError(), entity.getSentCount(), entity.getInvalidatedCount(),
                entity.getFailedCount(), entity.getCreatedAt());
    }
}
