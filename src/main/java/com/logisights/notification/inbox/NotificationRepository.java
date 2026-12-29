package com.logisights.notification.inbox;

import io.quarkus.hibernate.orm.panache.PanacheRepositoryBase;
import io.quarkus.panache.common.Sort;
import jakarta.enterprise.context.ApplicationScoped;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@ApplicationScoped
public class NotificationRepository implements PanacheRepositoryBase<NotificationEntity, UUID> {

    List<NotificationEntity> latest(UUID userId, boolean unreadOnly, NotificationType type, int limit) {
        String query = "userId = ?1" + (unreadOnly ? " and readAt is null" : "");
        Sort newestFirst = Sort.descending("createdAt");
        return (type == null ? find(query, newestFirst, userId) : find(query + " and type = ?2", newestFirst, userId, type))
                .page(0, limit).list();
    }

    long countUnread(UUID userId) {
        return count("userId = ?1 and readAt is null", userId);
    }

    int markRead(UUID userId, UUID id) {
        return update("readAt = ?1 where id = ?2 and userId = ?3 and readAt is null", Instant.now(), id, userId);
    }

    int markAllRead(UUID userId) {
        return update("readAt = ?1 where userId = ?2 and readAt is null", Instant.now(), userId);
    }
}
