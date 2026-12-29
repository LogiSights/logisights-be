package com.logisights.notification.inbox;

import java.util.List;

/** {@code unread} counts everything unread, also what the filter leaves out. */
public record InboxDto(long unread, List<NotificationDto> items) {
}
