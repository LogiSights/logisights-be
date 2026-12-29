package com.logisights.notification.inbox;

import java.time.Instant;
import java.util.UUID;

public record NotificationDto(UUID id, NotificationType type, String title, String body, String link,
                              boolean read, Instant createdAt) {

    static NotificationDto from(NotificationEntity entity) {
        return new NotificationDto(entity.id, entity.type, entity.title, entity.body, entity.link,
                entity.readAt != null, entity.createdAt);
    }
}
